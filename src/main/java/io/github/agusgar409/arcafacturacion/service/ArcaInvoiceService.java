package io.github.agusgar409.arcafacturacion.service;

import io.github.agusgar409.arcafacturacion.config.ArcaProperties;
import io.github.agusgar409.arcafacturacion.exception.ArcaBusinessException;
import io.github.agusgar409.arcafacturacion.exception.ArcaResourceNotFoundException;
import io.github.agusgar409.arcafacturacion.model.ArcaFiscalConfig;
import io.github.agusgar409.arcafacturacion.model.ArcaInvoice;
import io.github.agusgar409.arcafacturacion.model.enums.ArcaInvoiceDocumentType;
import io.github.agusgar409.arcafacturacion.model.enums.ArcaInvoiceStatus;
import io.github.agusgar409.arcafacturacion.model.enums.CondicionIva;
import io.github.agusgar409.arcafacturacion.qr.ArcaQrGenerator;
import io.github.agusgar409.arcafacturacion.repository.ArcaFiscalConfigRepository;
import io.github.agusgar409.arcafacturacion.repository.ArcaInvoiceRepository;
import io.github.agusgar409.arcafacturacion.service.dto.ArcaComprobanteCheckResponse;
import io.github.agusgar409.arcafacturacion.service.dto.ArcaInvoiceResponse;
import io.github.agusgar409.arcafacturacion.service.dto.CrearComprobanteRequest;
import io.github.agusgar409.arcafacturacion.soap.ArcaCredentials;
import io.github.agusgar409.arcafacturacion.soap.ArcaTransientException;
import io.github.agusgar409.arcafacturacion.soap.ArcaWsaaService;
import io.github.agusgar409.arcafacturacion.soap.ArcaWsfeGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Orquesta la emisión de comprobantes electrónicos ante ARCA.
 *
 * <p>El host genera una {@code FACTURA} llamando a {@link #crearComprobantePendiente} tras
 * confirmar el hecho de negocio que factura (p. ej. un pago aprobado); las devoluciones/anulaciones
 * generan una {@code NOTA_CREDITO} ({@link #crearNotaCredito}). En ambos casos el comprobante nace
 * {@code PENDING} y se emite después ({@link #emitir}, o el scheduler embebido), para no bloquear
 * el flujo del host ni acoplarlo a la disponibilidad de ARCA.</p>
 */
@Service
public class ArcaInvoiceService {

    private static final Logger log = LoggerFactory.getLogger(ArcaInvoiceService.class);

    /** Servicio de ARCA usado para facturar. */
    private static final String SERVICE_WSFE = "wsfe";

    /** Zona horaria del emisor: la fecha del comprobante ({@code CbteFch}) debe ser la de Argentina. */
    private static final ZoneId ZONA_ARGENTINA = ZoneId.of("America/Argentina/Buenos_Aires");

    // Códigos ARCA de tipo de comprobante.
    private static final int CBTE_FACTURA_B = 6;
    private static final int CBTE_FACTURA_C = 11;
    private static final int CBTE_NOTA_CREDITO_B = 8;
    private static final int CBTE_NOTA_CREDITO_C = 13;

    // Receptor consumidor final (caso por defecto; el host puede ampliar esto en una versión futura).
    private static final int DOC_TIPO_CONSUMIDOR_FINAL = 99;
    private static final long DOC_NRO_CONSUMIDOR_FINAL = 0L;
    private static final int COND_IVA_RECEPTOR_CONSUMIDOR_FINAL = 5;

    // Concepto: productos.
    private static final int CONCEPTO_PRODUCTOS = 1;

    // IVA general 21%: id de alícuota ARCA y factor.
    private static final int IVA_ALICUOTA_21 = 5;
    private static final BigDecimal IVA_FACTOR_21 = new BigDecimal("1.21");

    private final ArcaInvoiceRepository invoiceRepository;
    private final ArcaFiscalConfigRepository fiscalConfigRepository;
    private final ArcaWsaaService wsaaService;
    private final ArcaWsfeGateway wsfeGateway;
    private final ArcaQrGenerator qrGenerator;
    private final ArcaProperties properties;

    /** Auto-referencia (proxy) para que las fases transaccionales de la emisión crucen el proxy. */
    private ArcaInvoiceService self;

    public ArcaInvoiceService(ArcaInvoiceRepository invoiceRepository,
                              ArcaFiscalConfigRepository fiscalConfigRepository,
                              ArcaWsaaService wsaaService,
                              ArcaWsfeGateway wsfeGateway,
                              ArcaQrGenerator qrGenerator,
                              ArcaProperties properties) {
        this.invoiceRepository = invoiceRepository;
        this.fiscalConfigRepository = fiscalConfigRepository;
        this.wsaaService = wsaaService;
        this.wsfeGateway = wsfeGateway;
        this.qrGenerator = qrGenerator;
        this.properties = properties;
    }

    @Autowired
    public void setSelf(@Lazy ArcaInvoiceService self) {
        this.self = self;
    }

    /** Devuelve el proxy auto-inyectado, o {@code this} en tests sin contexto Spring. */
    private ArcaInvoiceService self() {
        return self != null ? self : this;
    }

    /**
     * Crea la factura en estado {@code PENDING} para un hecho de negocio del host. Idempotente:
     * si ya existe una factura para esa {@code externalReference}, no hace nada.
     *
     * <p>Pensado para invocarse dentro de la misma transacción en la que el host confirma el hecho
     * que factura (p. ej. un webhook de pago); no contacta a ARCA.</p>
     */
    @Transactional
    public void crearComprobantePendiente(CrearComprobanteRequest request) {
        if (invoiceRepository.existsByExternalReferenceAndDocumentType(
                request.externalReference(), ArcaInvoiceDocumentType.FACTURA)) {
            return;
        }
        ArcaInvoice invoice = ArcaInvoice.builder()
                .externalReference(request.externalReference())
                .tenantId(request.tenantId())
                .documentType(ArcaInvoiceDocumentType.FACTURA)
                .importeTotal(request.importeTotal())
                .build();
        invoiceRepository.save(invoice);
        log.info("Factura PENDING creada para la referencia {}", request.externalReference());
    }

    /**
     * Crea una nota de crédito (devolución/anulación) sobre la factura de un hecho de negocio.
     *
     * @param tenantId           tenant dueño del comprobante (scope de seguridad)
     * @param externalReference  hecho de negocio cuya factura se reversa
     * @param monto              importe a acreditar; {@code null} para el total pendiente de la factura
     * @return la nota de crédito creada en estado {@code PENDING}
     */
    @Transactional
    public ArcaInvoiceResponse crearNotaCredito(UUID tenantId, UUID externalReference, BigDecimal monto) {
        List<ArcaInvoice> comprobantes = invoiceRepository.findByExternalReferenceOrderByCreatedAtAsc(externalReference);
        if (comprobantes.isEmpty()) {
            throw new ArcaResourceNotFoundException("La referencia no tiene comprobantes");
        }
        // Scope: todos los comprobantes comparten el mismo tenant.
        UUID owner = comprobantes.get(0).getTenantId();
        if (!owner.equals(tenantId)) {
            throw new ArcaResourceNotFoundException("La referencia no tiene comprobantes");
        }

        ArcaInvoice factura = comprobantes.stream()
                .filter(i -> i.getDocumentType() == ArcaInvoiceDocumentType.FACTURA)
                .filter(i -> i.getStatus() == ArcaInvoiceStatus.AUTHORIZED)
                .findFirst()
                .orElseThrow(() -> new ArcaBusinessException(
                        "No se puede generar una nota de crédito: la referencia no tiene una factura autorizada"));

        // Monto ya acreditado por notas de crédito previas (incluye las en curso).
        BigDecimal yaAcreditado = invoiceRepository.findByComprobanteAsociadoId(factura.getId()).stream()
                .filter(nc -> nc.getStatus() != ArcaInvoiceStatus.FAILED)
                .map(ArcaInvoice::getImporteTotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal restante = factura.getImporteTotal().subtract(yaAcreditado);

        BigDecimal importe = (monto != null ? monto : restante).setScale(2, RoundingMode.HALF_UP);
        if (importe.signum() <= 0) {
            throw new ArcaBusinessException("El monto de la nota de crédito debe ser mayor a cero");
        }
        if (importe.compareTo(restante) > 0) {
            throw new ArcaBusinessException(
                    "El monto supera el saldo de la factura disponible para acreditar (" + restante + ")");
        }

        ArcaInvoice nc = ArcaInvoice.builder()
                .externalReference(factura.getExternalReference())
                .tenantId(factura.getTenantId())
                .documentType(ArcaInvoiceDocumentType.NOTA_CREDITO)
                .comprobanteAsociado(factura)
                .importeTotal(importe)
                .build();
        ArcaInvoice saved = invoiceRepository.save(nc);
        log.info("Nota de crédito PENDING creada sobre la factura {} (referencia {}, monto {})",
                factura.getId(), externalReference, importe);
        return ArcaInvoiceResponse.of(saved);
    }

    /**
     * Emite un comprobante pendiente/fallido (factura o nota de crédito) en <strong>tres fases</strong>
     * para ser idempotente ante fallos: (1) {@link #prepararEmision} reserva el número y lo persiste
     * en estado {@code EMITTING} <em>antes</em> de pedir el CAE; (2) se solicita el CAE a ARCA fuera de
     * toda transacción; (3) {@link #registrarResultado} guarda el CAE+QR. Si el paso 3 nunca se
     * completa (crash/commit fallido), la próxima corrida recupera el CAE ya otorgado consultando a
     * ARCA por el número reservado, sin dejar CAE huérfanos ni saltear numeración.
     *
     * @param invoiceId id del comprobante a emitir
     */
    public void emitir(UUID invoiceId) {
        Preparacion prep;
        try {
            prep = self().prepararEmision(invoiceId);
        } catch (ArcaTransientException e) {
            self().registrarTransitorioPreNumeracion(invoiceId, e.getMessage());
            return;
        } catch (Exception e) {
            self().registrarFallido(invoiceId, e.getMessage());
            return;
        }
        if (prep == null || prep.finalizado()) {
            return;
        }

        try {
            ArcaWsfeGateway.CaeResult result =
                    wsfeGateway.solicitarCae(prep.wsfeUrl(), prep.creds(), prep.request());
            self().registrarResultado(invoiceId, result, prep.cuit());
        } catch (ArcaTransientException e) {
            // El número ya quedó reservado (EMITTING). No se toca el estado: la próxima corrida
            // recupera vía FECompConsultar por si ARCA llegó a otorgar el CAE pese al error de red.
            self().registrarTransitorioConNumero(invoiceId, e.getMessage());
        } catch (Exception e) {
            self().registrarFallido(invoiceId, e.getMessage());
        }
    }

    /**
     * Recorre y (re)emite todos los comprobantes pendientes/fallidos candidatos. Es el método que
     * invoca el scheduler embebido; también puede llamarse manualmente si el host desactivó ese
     * scheduler (ver {@code arca.emission.scheduler-enabled}) para envolverlo con su propia
     * estrategia de scheduling/lock distribuido.
     *
     * @return la cantidad de comprobantes procesados en esta corrida
     */
    // Sin @Transactional a propósito: cada emitir(id) abre sus propias transacciones (vía el proxy
    // self()) para que cada fase de la saga (reservar número, pedir CAE, persistir resultado) tenga
    // su propio commit independiente. Envolver este método en una transacción anularía ese aislamiento.
    public int procesarPendientes() {
        List<ArcaInvoiceStatus> estados =
                List.of(ArcaInvoiceStatus.PENDING, ArcaInvoiceStatus.EMITTING, ArcaInvoiceStatus.FAILED);
        List<UUID> ids = invoiceRepository
                .findByStatusInAndIntentosLessThan(estados, properties.getMaxEmissionAttempts())
                .stream()
                .map(ArcaInvoice::getId)
                .toList();
        if (ids.isEmpty()) {
            return 0;
        }
        log.info("Emitiendo {} comprobante(s) ante ARCA", ids.size());
        for (UUID id : ids) {
            emitir(id);
        }
        return ids.size();
    }

    /**
     * Fase 1: resuelve config/IVA, autentica, recupera un CAE pendiente o numera y reserva el número
     * (estado {@code EMITTING}), todo en una transacción que commitea antes de pedir el CAE.
     *
     * @return los datos para solicitar el CAE, o una preparación {@code finalizado()} si no hay nada
     *         que pedir (comprobante inexistente, ya autorizado, sin config, o recuperado en el acto)
     */
    @Transactional
    public Preparacion prepararEmision(UUID invoiceId) {
        ArcaInvoice invoice = invoiceRepository.findById(invoiceId).orElse(null);
        if (invoice == null || invoice.getStatus() == ArcaInvoiceStatus.AUTHORIZED) {
            return Preparacion.terminada();
        }

        ArcaFiscalConfig config = fiscalConfigRepository.findByTenantId(invoice.getTenantId()).orElse(null);
        if (config == null) {
            invoice.marcarFallido("El tenant no tiene configuración fiscal de ARCA");
            invoiceRepository.save(invoice);
            return Preparacion.terminada();
        }

        DatosFiscales datos = calcularDatosFiscales(
                config.getCondicionIva(), invoice.getImporteTotal(), invoice.getDocumentType());
        long cuit = Long.parseLong(config.getCuit());
        String wsfeUrl = properties.endpointsFor(config.getEnvironment()).getWsfeUrl();
        ArcaCredentials creds = wsaaService.getCredentials(config, SERVICE_WSFE);

        // Recuperación: una corrida previa ya reservó número y llamó (o intentó llamar) a ARCA.
        if (invoice.getStatus() == ArcaInvoiceStatus.EMITTING && invoice.getCbteNumero() != null) {
            Optional<ArcaWsfeGateway.CaeResult> existente = wsfeGateway.consultarComprobante(
                    wsfeUrl, creds, cuit, invoice.getPuntoVenta(), invoice.getCbteTipo(), invoice.getCbteNumero());
            if (existente.isPresent() && existente.get().aprobado()) {
                aplicarAutorizacion(invoice, existente.get(), cuit);
                invoiceRepository.save(invoice);
                log.info("Comprobante {} recuperado: ya estaba autorizado en ARCA con CAE {}",
                        invoiceId, existente.get().cae());
                return Preparacion.terminada();
            }
            // No existe en ARCA: el número sigue libre, se reusa para no dejar huecos.
            return new Preparacion(false, wsfeUrl, creds, cuit, construirRequest(invoice, datos, cuit));
        }

        // Emisión fresca: numerar y reservar (EMITTING) antes de pedir el CAE.
        long ultimo = wsfeGateway.consultarUltimoComprobante(
                wsfeUrl, creds, cuit, config.getPuntoVenta(), datos.cbteTipo());
        long cbteNumero = ultimo + 1;
        LocalDate fecha = LocalDate.now(ZONA_ARGENTINA);
        invoice.marcarEmitiendo(
                datos.cbteTipo(), config.getPuntoVenta(),
                DOC_TIPO_CONSUMIDOR_FINAL, DOC_NRO_CONSUMIDOR_FINAL,
                datos.neto(), datos.iva(), datos.total(), cbteNumero, fecha);
        invoiceRepository.save(invoice);
        return new Preparacion(false, wsfeUrl, creds, cuit, construirRequest(invoice, datos, cuit));
    }

    /** Fase 3: guarda el resultado del CAE (autorizado → CAE+QR; rechazado → FALLIDO). */
    @Transactional
    public void registrarResultado(UUID invoiceId, ArcaWsfeGateway.CaeResult result, long cuit) {
        ArcaInvoice invoice = invoiceRepository.findById(invoiceId).orElse(null);
        if (invoice == null) {
            return;
        }
        if (!result.aprobado()) {
            invoice.marcarFallido(result.mensaje());
            invoiceRepository.save(invoice);
            log.warn("ARCA rechazó el comprobante {} de la referencia {}: {}",
                    invoiceId, invoice.getExternalReference(), result.mensaje());
            return;
        }
        aplicarAutorizacion(invoice, result, cuit);
        invoiceRepository.save(invoice);
        log.info("Comprobante {} autorizado: CAE {} (vto {})", invoiceId, result.cae(), result.caeVencimiento());
    }

    /** Marca FALLIDO definitivo (consume un intento). */
    @Transactional
    public void registrarFallido(UUID invoiceId, String mensaje) {
        invoiceRepository.findById(invoiceId).ifPresent(invoice -> {
            invoice.marcarFallido(mensaje);
            invoiceRepository.save(invoice);
            log.error("Falló la emisión del comprobante {}: {}", invoiceId, mensaje);
        });
    }

    /** Fallo transitorio antes de numerar: queda PENDING, no consume intentos. */
    @Transactional
    public void registrarTransitorioPreNumeracion(UUID invoiceId, String mensaje) {
        invoiceRepository.findById(invoiceId).ifPresent(invoice -> {
            invoice.marcarReintentable(mensaje);
            invoiceRepository.save(invoice);
            log.warn("Emisión del comprobante {} falló transitoriamente (pre-numeración), se reintentará: {}",
                    invoiceId, mensaje);
        });
    }

    /** Fallo transitorio con número ya reservado: queda EMITTING para recuperación, no consume intentos. */
    @Transactional
    public void registrarTransitorioConNumero(UUID invoiceId, String mensaje) {
        invoiceRepository.findById(invoiceId).ifPresent(invoice -> {
            invoice.registrarErrorTransitorioEmitiendo(mensaje);
            invoiceRepository.save(invoice);
            log.warn("Emisión del comprobante {} (número {}) quedó pendiente de confirmación, se recuperará: {}",
                    invoiceId, invoice.getCbteNumero(), mensaje);
        });
    }

    /** Aplica el CAE y construye el QR sobre el comprobante (datos ya reservados en EMITTING). */
    private void aplicarAutorizacion(ArcaInvoice invoice, ArcaWsfeGateway.CaeResult result, long cuit) {
        String qrUrl = qrGenerator.buildQrUrl(
                invoice.getCbteFecha(), cuit, invoice.getPuntoVenta(), invoice.getCbteTipo(),
                invoice.getCbteNumero(), invoice.getImporteTotal(),
                invoice.getDocTipo(), invoice.getDocNro(), result.cae());
        invoice.marcarAutorizado(result.cae(), result.caeVencimiento(), qrUrl);
    }

    /** Arma el request de CAE a partir del comprobante ya numerado y los importes calculados. */
    private ArcaWsfeGateway.ComprobanteRequest construirRequest(ArcaInvoice invoice, DatosFiscales datos, long cuit) {
        return new ArcaWsfeGateway.ComprobanteRequest(
                cuit, invoice.getPuntoVenta(), datos.cbteTipo(), CONCEPTO_PRODUCTOS,
                invoice.getDocTipo(), invoice.getDocNro(), invoice.getCbteNumero(), invoice.getCbteFecha(),
                datos.total(), datos.neto(), datos.iva(),
                COND_IVA_RECEPTOR_CONSUMIDOR_FINAL, datos.ivaAlicuotaId(),
                comprobanteAsociadoDe(invoice));
    }

    /** Devuelve los comprobantes (factura + notas de crédito) de una referencia, scope al tenant. */
    @Transactional(readOnly = true)
    public List<ArcaInvoiceResponse> getComprobantesByExternalReference(UUID tenantId, UUID externalReference) {
        List<ArcaInvoice> comprobantes = invoiceRepository.findByExternalReferenceOrderByCreatedAtAsc(externalReference);
        if (comprobantes.isEmpty()) {
            return List.of();
        }
        UUID owner = comprobantes.get(0).getTenantId();
        if (!owner.equals(tenantId)) {
            return List.of();
        }
        return comprobantes.stream().map(ArcaInvoiceResponse::of).toList();
    }

    /** Renderiza el QR de un comprobante autorizado como PNG, scope al tenant. */
    @Transactional(readOnly = true)
    public byte[] getQrPng(UUID tenantId, UUID invoiceId) {
        ArcaInvoice invoice = invoiceRepository.findByIdAndTenantId(invoiceId, tenantId)
                .orElseThrow(() -> new ArcaResourceNotFoundException("Comprobante no encontrado"));
        if (invoice.getQrUrl() == null || invoice.getQrUrl().isBlank()) {
            throw new ArcaBusinessException("El comprobante todavía no tiene QR (no está autorizado)");
        }
        return qrGenerator.renderPng(invoice.getQrUrl());
    }

    /** Consulta en vivo un comprobante contra ARCA (FECompConsultar), scope al tenant. */
    @Transactional(readOnly = true)
    public ArcaComprobanteCheckResponse consultarEnArca(UUID tenantId, UUID invoiceId) {
        ArcaInvoice invoice = invoiceRepository.findByIdAndTenantId(invoiceId, tenantId)
                .orElseThrow(() -> new ArcaResourceNotFoundException("Comprobante no encontrado"));
        if (invoice.getCbteNumero() == null) {
            throw new ArcaBusinessException("Este comprobante todavía no fue numerado/enviado a ARCA");
        }
        ArcaFiscalConfig config = fiscalConfigRepository.findByTenantId(tenantId)
                .orElseThrow(() -> new ArcaBusinessException("El tenant no tiene configuración fiscal de ARCA"));

        long cuit = Long.parseLong(config.getCuit());
        String wsfeUrl = properties.endpointsFor(config.getEnvironment()).getWsfeUrl();
        ArcaCredentials creds = wsaaService.getCredentials(config, SERVICE_WSFE);

        Optional<ArcaWsfeGateway.CaeResult> result = wsfeGateway.consultarComprobante(
                wsfeUrl, creds, cuit, invoice.getPuntoVenta(), invoice.getCbteTipo(), invoice.getCbteNumero());
        return ArcaComprobanteCheckResponse.of(config.getEnvironment(), result);
    }

    /** Construye la referencia al comprobante asociado para una nota de crédito (null en facturas). */
    private ArcaWsfeGateway.ComprobanteAsociado comprobanteAsociadoDe(ArcaInvoice invoice) {
        ArcaInvoice original = invoice.getComprobanteAsociado();
        if (invoice.getDocumentType() != ArcaInvoiceDocumentType.NOTA_CREDITO || original == null) {
            return null;
        }
        return new ArcaWsfeGateway.ComprobanteAsociado(
                original.getCbteTipo(), original.getPuntoVenta(), original.getCbteNumero());
    }

    /**
     * Calcula tipo de comprobante e importes según la condición de IVA del emisor y el tipo de
     * documento. Los precios se asumen IVA incluido (precio final al público), así que para
     * Responsable Inscripto se desglosa el neto y el IVA del total.
     */
    DatosFiscales calcularDatosFiscales(CondicionIva condicion, BigDecimal total,
                                        ArcaInvoiceDocumentType documentType) {
        boolean esNotaCredito = documentType == ArcaInvoiceDocumentType.NOTA_CREDITO;
        BigDecimal totalRedondeado = total.setScale(2, RoundingMode.HALF_UP);
        if (condicion == CondicionIva.RESPONSABLE_INSCRIPTO) {
            BigDecimal neto = totalRedondeado.divide(IVA_FACTOR_21, 2, RoundingMode.HALF_UP);
            BigDecimal iva = totalRedondeado.subtract(neto);
            int tipo = esNotaCredito ? CBTE_NOTA_CREDITO_B : CBTE_FACTURA_B;
            return new DatosFiscales(tipo, neto, iva, totalRedondeado, IVA_ALICUOTA_21);
        }
        // Monotributo / Exento → Factura C / NC C, sin discriminar IVA.
        int tipo = esNotaCredito ? CBTE_NOTA_CREDITO_C : CBTE_FACTURA_C;
        return new DatosFiscales(tipo, totalRedondeado, BigDecimal.ZERO.setScale(2), totalRedondeado, null);
    }

    /** Datos fiscales calculados para una emisión. */
    record DatosFiscales(int cbteTipo, BigDecimal neto, BigDecimal iva,
                         BigDecimal total, Integer ivaAlicuotaId) {}

    /**
     * Resultado de la fase de preparación. Si {@link #finalizado} es {@code true} no hay que pedir
     * el CAE (nada que emitir, ya autorizado o recuperado en el acto); en caso contrario trae los
     * datos para la llamada a {@code FECAESolicitar}.
     */
    record Preparacion(boolean finalizado, String wsfeUrl, ArcaCredentials creds, long cuit,
                       ArcaWsfeGateway.ComprobanteRequest request) {
        static Preparacion terminada() {
            return new Preparacion(true, null, null, 0L, null);
        }
    }
}
