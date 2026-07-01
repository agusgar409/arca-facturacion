package io.github.agusgar409.arcafacturacion.model;

import io.github.agusgar409.arcafacturacion.model.enums.ArcaInvoiceDocumentType;
import io.github.agusgar409.arcafacturacion.model.enums.ArcaInvoiceStatus;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.UuidGenerator;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Comprobante electrónico emitido (o por emitir) ante ARCA para un hecho de facturación del host
 * (un pago, una orden, lo que el host decida representar con {@link #externalReference}).
 *
 * <p>{@code externalReference} y {@code tenantId} son identificadores opacos para la librería: no
 * hay FK hacia ninguna tabla de negocio del host (pagos, restaurantes, cuentas, etc.) — el host es
 * dueño de esa relación. Un mismo {@code externalReference} puede tener varios comprobantes: la
 * factura y una o más notas de crédito (referenciadas vía {@link #comprobanteAsociado}).</p>
 *
 * <p>Nace en estado {@link ArcaInvoiceStatus#PENDING}; el scheduler de emisión (o una llamada
 * manual a {@code procesarPendientes()}) solicita el CAE y lo lleva a
 * {@link ArcaInvoiceStatus#AUTHORIZED} o {@link ArcaInvoiceStatus#FAILED}. Un comprobante
 * autorizado es inmutable: cualquier corrección se hace con una nota de crédito.</p>
 */
@Entity
@Table(name = "arca_invoices")
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ArcaInvoice {

    @Id
    @GeneratedValue
    @UuidGenerator
    @Column(updatable = false, nullable = false)
    private UUID id;

    /**
     * Referencia opaca al hecho de negocio del host que origina este comprobante (p. ej. el id de
     * un pago). La librería no interpreta este valor ni lo valida contra ninguna tabla propia.
     */
    @Column(name = "external_reference", nullable = false, updatable = false)
    private UUID externalReference;

    /**
     * Identificador del tenant (restaurante/comercio/cuenta) dueño del comprobante, opaco para la
     * librería. Sostiene el índice único de numeración
     * {@code (tenant_id, cbte_tipo, punto_venta, cbte_numero)}.
     */
    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    /** Factura o nota de crédito. */
    @Enumerated(EnumType.STRING)
    @Column(name = "document_type", nullable = false, length = 20)
    @Builder.Default
    private ArcaInvoiceDocumentType documentType = ArcaInvoiceDocumentType.FACTURA;

    /**
     * Para una nota de crédito, el comprobante (factura) que reversa. {@code null} en facturas.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "comprobante_asociado_id")
    private ArcaInvoice comprobanteAsociado;

    /** Tipo de comprobante según ARCA (p. ej. 6 = Factura B, 11 = Factura C). */
    @Column(name = "cbte_tipo")
    private Integer cbteTipo;

    /** Punto de venta con el que se emitió (copiado de la config al emitir). */
    @Column(name = "punto_venta")
    private Integer puntoVenta;

    /** Número de comprobante asignado (secuencial por punto de venta y tipo). */
    @Column(name = "cbte_numero")
    private Long cbteNumero;

    /**
     * Fecha del comprobante ({@code CbteFch}), fijada al reservar el número en zona de Argentina.
     * Se persiste para que el QR y la recuperación ({@code FECompConsultar}) usen exactamente la
     * misma fecha con la que se solicitó el CAE.
     */
    @Column(name = "cbte_fecha")
    private LocalDate cbteFecha;

    /** Tipo de documento del receptor según ARCA (99 = consumidor final, 80 = CUIT, 96 = DNI). */
    @Column(name = "doc_tipo")
    private Integer docTipo;

    /** Número de documento del receptor (0 para consumidor final sin identificar). */
    @Column(name = "doc_nro")
    private Long docNro;

    @Column(name = "importe_neto", nullable = false)
    @Builder.Default
    private BigDecimal importeNeto = BigDecimal.ZERO;

    @Column(name = "importe_iva", nullable = false)
    @Builder.Default
    private BigDecimal importeIva = BigDecimal.ZERO;

    @Column(name = "importe_total", nullable = false)
    @Builder.Default
    private BigDecimal importeTotal = BigDecimal.ZERO;

    /** Código de Autorización Electrónico otorgado por ARCA. */
    @Column(length = 20)
    private String cae;

    /** Fecha de vencimiento del CAE. */
    @Column(name = "cae_vencimiento")
    private LocalDate caeVencimiento;

    /** URL del código QR obligatorio en el comprobante. */
    @Column(name = "qr_url", columnDefinition = "text")
    private String qrUrl;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private ArcaInvoiceStatus status = ArcaInvoiceStatus.PENDING;

    /** Último error de emisión (mensaje de ARCA o de red), si lo hubo. */
    @Column(name = "error_message", columnDefinition = "text")
    private String errorMessage;

    /** Cantidad de intentos de emisión realizados (para el tope de reintentos del scheduler). */
    @Column(nullable = false)
    @Builder.Default
    private Integer intentos = 0;

    /** Instante de creación (UTC; se muestra en zona de Argentina al exponerlo). */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Instante de autorización por ARCA (UTC), si fue autorizado. */
    @Column(name = "authorized_at")
    private Instant authorizedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = Instant.now();
    }

    // -------------------------------------------------------------------------
    // Métodos de dominio
    // -------------------------------------------------------------------------

    /**
     * Reserva el número y fija los importes/datos del receptor <strong>antes</strong> de solicitar
     * el CAE, dejando el comprobante en {@link ArcaInvoiceStatus#EMITTING}. Persistir este estado
     * antes de llamar a ARCA es lo que permite recuperar un CAE ya otorgado (vía
     * {@code FECompConsultar}) si el commit posterior falla, evitando CAE huérfanos y saltos de
     * numeración.
     */
    public void marcarEmitiendo(Integer cbteTipo, Integer puntoVenta,
                                Integer docTipo, Long docNro,
                                BigDecimal importeNeto, BigDecimal importeIva, BigDecimal importeTotal,
                                Long cbteNumero, LocalDate cbteFecha) {
        this.cbteTipo = cbteTipo;
        this.puntoVenta = puntoVenta;
        this.docTipo = docTipo;
        this.docNro = docNro;
        this.importeNeto = importeNeto;
        this.importeIva = importeIva;
        this.importeTotal = importeTotal;
        this.cbteNumero = cbteNumero;
        this.cbteFecha = cbteFecha;
        this.status = ArcaInvoiceStatus.EMITTING;
        this.errorMessage = null;
    }

    /**
     * Marca el comprobante como autorizado tras recibir el CAE de ARCA. El número ya fue reservado
     * en {@link #marcarEmitiendo}.
     *
     * @param cae             código de autorización
     * @param caeVencimiento  vencimiento del CAE
     * @param qrUrl           URL del QR a imprimir
     */
    public void marcarAutorizado(String cae, LocalDate caeVencimiento, String qrUrl) {
        this.cae = cae;
        this.caeVencimiento = caeVencimiento;
        this.qrUrl = qrUrl;
        this.status = ArcaInvoiceStatus.AUTHORIZED;
        this.errorMessage = null;
        this.authorizedAt = Instant.now();
    }

    /**
     * Marca un intento fallido <strong>definitivo</strong> de emisión, incrementando el contador
     * de intentos y guardando el mensaje de error para diagnóstico. Libera el número reservado
     * (lo pone en {@code null}) porque ARCA no otorgó CAE para él, de modo que el próximo intento
     * vuelva a numerar desde el último autorizado. Al superar el tope, el scheduler deja de
     * reintentar.
     */
    public void marcarFallido(String errorMessage) {
        this.status = ArcaInvoiceStatus.FAILED;
        this.errorMessage = errorMessage;
        this.cbteNumero = null;
        this.cbteFecha = null;
        this.intentos = (this.intentos == null ? 0 : this.intentos) + 1;
    }

    /**
     * Registra un fallo <strong>transitorio previo a la numeración</strong> (no se llegó a reservar
     * número: ARCA caída en el login, etc.): guarda el error, deja el comprobante en
     * {@code PENDING} y <em>no</em> incrementa el contador de intentos, para reintentar sin agotar
     * el tope.
     */
    public void marcarReintentable(String errorMessage) {
        this.status = ArcaInvoiceStatus.PENDING;
        this.errorMessage = errorMessage;
    }

    /**
     * Registra un fallo <strong>transitorio con número ya reservado</strong> (timeout/caída de ARCA
     * al solicitar el CAE): deja el comprobante en {@link ArcaInvoiceStatus#EMITTING} y no
     * incrementa el contador de intentos. La próxima corrida lo recupera consultando a ARCA por ese
     * número, por si el CAE llegó a otorgarse pese al error de red.
     */
    public void registrarErrorTransitorioEmitiendo(String errorMessage) {
        this.status = ArcaInvoiceStatus.EMITTING;
        this.errorMessage = errorMessage;
    }
}
