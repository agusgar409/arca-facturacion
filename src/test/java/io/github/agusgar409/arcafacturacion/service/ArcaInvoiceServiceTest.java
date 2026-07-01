package io.github.agusgar409.arcafacturacion.service;

import io.github.agusgar409.arcafacturacion.config.ArcaProperties;
import io.github.agusgar409.arcafacturacion.exception.ArcaBusinessException;
import io.github.agusgar409.arcafacturacion.exception.ArcaResourceNotFoundException;
import io.github.agusgar409.arcafacturacion.model.ArcaFiscalConfig;
import io.github.agusgar409.arcafacturacion.model.ArcaInvoice;
import io.github.agusgar409.arcafacturacion.model.enums.ArcaEnvironment;
import io.github.agusgar409.arcafacturacion.model.enums.ArcaInvoiceDocumentType;
import io.github.agusgar409.arcafacturacion.model.enums.ArcaInvoiceStatus;
import io.github.agusgar409.arcafacturacion.model.enums.CondicionIva;
import io.github.agusgar409.arcafacturacion.qr.ArcaQrGenerator;
import io.github.agusgar409.arcafacturacion.repository.ArcaFiscalConfigRepository;
import io.github.agusgar409.arcafacturacion.repository.ArcaInvoiceRepository;
import io.github.agusgar409.arcafacturacion.service.dto.ArcaComprobanteCheckResponse;
import io.github.agusgar409.arcafacturacion.service.dto.CrearComprobanteRequest;
import io.github.agusgar409.arcafacturacion.soap.ArcaCredentials;
import io.github.agusgar409.arcafacturacion.soap.ArcaTransientException;
import io.github.agusgar409.arcafacturacion.soap.ArcaWsaaService;
import io.github.agusgar409.arcafacturacion.soap.ArcaWsfeGateway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ArcaInvoiceServiceTest {

    private ArcaInvoiceRepository invoiceRepository;
    private ArcaFiscalConfigRepository fiscalConfigRepository;
    private ArcaWsaaService wsaaService;
    private ArcaWsfeGateway wsfeGateway;
    private ArcaQrGenerator qrGenerator;
    private ArcaInvoiceService service;

    private final UUID tenantId = UUID.randomUUID();
    private final UUID externalReference = UUID.randomUUID();
    private final UUID invoiceId = UUID.randomUUID();
    private final ArcaCredentials creds = new ArcaCredentials("TOK", "SGN");

    private ArcaInvoice invoice;

    @BeforeEach
    void setUp() {
        invoiceRepository = mock(ArcaInvoiceRepository.class);
        fiscalConfigRepository = mock(ArcaFiscalConfigRepository.class);
        wsaaService = mock(ArcaWsaaService.class);
        wsfeGateway = mock(ArcaWsfeGateway.class);
        qrGenerator = mock(ArcaQrGenerator.class);

        ArcaProperties properties = new ArcaProperties();
        properties.getHomologacion().setWsfeUrl("http://wsfe.test/service.asmx");

        service = new ArcaInvoiceService(invoiceRepository, fiscalConfigRepository,
                wsaaService, wsfeGateway, qrGenerator, properties);

        invoice = ArcaInvoice.builder()
                .tenantId(tenantId)
                .externalReference(externalReference)
                .importeTotal(new BigDecimal("121.00"))
                .build();
        when(invoiceRepository.findById(invoiceId)).thenReturn(Optional.of(invoice));
        when(invoiceRepository.save(any(ArcaInvoice.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private ArcaFiscalConfig config(CondicionIva condicion) {
        return ArcaFiscalConfig.builder()
                .tenantId(tenantId)
                .cuit("20111111112")
                .condicionIva(condicion)
                .puntoVenta(1)
                .environment(ArcaEnvironment.HOMOLOGACION)
                .build();
    }

    @Test
    void crearComprobantePendienteIsIdempotent() {
        when(invoiceRepository.existsByExternalReferenceAndDocumentType(externalReference, ArcaInvoiceDocumentType.FACTURA))
                .thenReturn(true);

        service.crearComprobantePendiente(new CrearComprobanteRequest(tenantId, externalReference, new BigDecimal("121.00")));

        verify(invoiceRepository, never()).save(any());
    }

    @Test
    void crearComprobantePendienteSavesNewInvoice() {
        when(invoiceRepository.existsByExternalReferenceAndDocumentType(externalReference, ArcaInvoiceDocumentType.FACTURA))
                .thenReturn(false);

        service.crearComprobantePendiente(new CrearComprobanteRequest(tenantId, externalReference, new BigDecimal("121.00")));

        verify(invoiceRepository).save(any(ArcaInvoice.class));
    }

    @Test
    void emitirAuthorizesMonotributoAsFacturaC() {
        when(fiscalConfigRepository.findByTenantId(tenantId))
                .thenReturn(Optional.of(config(CondicionIva.MONOTRIBUTO)));
        when(wsaaService.getCredentials(any(), eq("wsfe"))).thenReturn(creds);
        when(wsfeGateway.consultarUltimoComprobante(anyString(), eq(creds), eq(20111111112L), eq(1), eq(11)))
                .thenReturn(10L);
        when(wsfeGateway.solicitarCae(anyString(), eq(creds), any()))
                .thenReturn(new ArcaWsfeGateway.CaeResult(true, "CAE123", LocalDate.of(2026, 7, 1), 11, null));
        when(qrGenerator.buildQrUrl(any(), anyLong(), anyInt(), anyInt(), anyLong(), any(), anyInt(), anyLong(), anyString()))
                .thenReturn("http://qr");

        service.emitir(invoiceId);

        assertThat(invoice.getStatus()).isEqualTo(ArcaInvoiceStatus.AUTHORIZED);
        assertThat(invoice.getCae()).isEqualTo("CAE123");
        assertThat(invoice.getCbteNumero()).isEqualTo(11L);
        assertThat(invoice.getCbteTipo()).isEqualTo(11);
        assertThat(invoice.getQrUrl()).isEqualTo("http://qr");
        assertThat(invoice.getImporteIva()).isEqualByComparingTo("0.00");
        assertThat(invoice.getImporteNeto()).isEqualByComparingTo("121.00");
    }

    @Test
    void emitirNotaCreditoUsesCreditNoteTypeAndAssociatedInvoice() {
        ArcaInvoice original = ArcaInvoice.builder()
                .tenantId(tenantId)
                .externalReference(externalReference)
                .documentType(ArcaInvoiceDocumentType.FACTURA)
                .cbteTipo(11).puntoVenta(1).cbteNumero(5L)
                .importeTotal(new BigDecimal("121.00"))
                .build();
        ArcaInvoice nc = ArcaInvoice.builder()
                .tenantId(tenantId)
                .externalReference(externalReference)
                .documentType(ArcaInvoiceDocumentType.NOTA_CREDITO)
                .comprobanteAsociado(original)
                .importeTotal(new BigDecimal("121.00"))
                .build();
        UUID ncId = UUID.randomUUID();
        when(invoiceRepository.findById(ncId)).thenReturn(Optional.of(nc));
        when(fiscalConfigRepository.findByTenantId(tenantId))
                .thenReturn(Optional.of(config(CondicionIva.MONOTRIBUTO)));
        when(wsaaService.getCredentials(any(), eq("wsfe"))).thenReturn(creds);
        when(wsfeGateway.consultarUltimoComprobante(anyString(), eq(creds), eq(20111111112L), eq(1), eq(13)))
                .thenReturn(2L);
        when(qrGenerator.buildQrUrl(any(), anyLong(), anyInt(), anyInt(), anyLong(), any(), anyInt(), anyLong(), anyString()))
                .thenReturn("http://qr");

        var captor = org.mockito.ArgumentCaptor.forClass(ArcaWsfeGateway.ComprobanteRequest.class);
        when(wsfeGateway.solicitarCae(anyString(), eq(creds), captor.capture()))
                .thenReturn(new ArcaWsfeGateway.CaeResult(true, "CAE-NC", LocalDate.of(2026, 7, 1), 3, null));

        service.emitir(ncId);

        assertThat(nc.getStatus()).isEqualTo(ArcaInvoiceStatus.AUTHORIZED);
        assertThat(nc.getCbteTipo()).isEqualTo(13);
        assertThat(captor.getValue().comprobanteAsociado()).isNotNull();
        assertThat(captor.getValue().comprobanteAsociado().numero()).isEqualTo(5L);
    }

    @Test
    void emitirReservesNumberAsEmittingBeforeRequestingCae() {
        when(fiscalConfigRepository.findByTenantId(tenantId))
                .thenReturn(Optional.of(config(CondicionIva.MONOTRIBUTO)));
        when(wsaaService.getCredentials(any(), eq("wsfe"))).thenReturn(creds);
        when(wsfeGateway.consultarUltimoComprobante(anyString(), eq(creds), eq(20111111112L), eq(1), eq(11)))
                .thenReturn(10L);
        // El CAE falla transitoriamente: el comprobante debe quedar EMITTING (número reservado) sin
        // consumir intentos, para que la próxima corrida lo recupere.
        when(wsfeGateway.solicitarCae(anyString(), eq(creds), any()))
                .thenThrow(new ArcaTransientException("timeout al pedir el CAE"));

        service.emitir(invoiceId);

        assertThat(invoice.getStatus()).isEqualTo(ArcaInvoiceStatus.EMITTING);
        assertThat(invoice.getCbteNumero()).isEqualTo(11L);
        assertThat(invoice.getIntentos()).isZero();
    }

    @Test
    void emitirRecoversAlreadyAuthorizedCaeWithoutReRequesting() {
        // Una corrida previa dejó el comprobante EMITTING con número reservado.
        invoice.marcarEmitiendo(11, 1, 99, 0L,
                new BigDecimal("121.00"), BigDecimal.ZERO, new BigDecimal("121.00"), 11L, LocalDate.now());
        when(fiscalConfigRepository.findByTenantId(tenantId))
                .thenReturn(Optional.of(config(CondicionIva.MONOTRIBUTO)));
        when(wsaaService.getCredentials(any(), eq("wsfe"))).thenReturn(creds);
        when(wsfeGateway.consultarComprobante(anyString(), eq(creds), eq(20111111112L), eq(1), eq(11), eq(11L)))
                .thenReturn(Optional.of(new ArcaWsfeGateway.CaeResult(
                        true, "CAE-REC", LocalDate.of(2026, 7, 1), 11L, null)));
        when(qrGenerator.buildQrUrl(any(), anyLong(), anyInt(), anyInt(), anyLong(), any(), anyInt(), anyLong(), anyString()))
                .thenReturn("http://qr");

        service.emitir(invoiceId);

        assertThat(invoice.getStatus()).isEqualTo(ArcaInvoiceStatus.AUTHORIZED);
        assertThat(invoice.getCae()).isEqualTo("CAE-REC");
        assertThat(invoice.getCbteNumero()).isEqualTo(11L);
        verify(wsfeGateway, never()).solicitarCae(anyString(), any(), any());
        verify(wsfeGateway, never()).consultarUltimoComprobante(anyString(), any(), anyLong(), anyInt(), anyInt());
    }

    @Test
    void emitirReusesReservedNumberWhenArcaHasNoSuchComprobante() {
        invoice.marcarEmitiendo(11, 1, 99, 0L,
                new BigDecimal("121.00"), BigDecimal.ZERO, new BigDecimal("121.00"), 11L, LocalDate.now());
        when(fiscalConfigRepository.findByTenantId(tenantId))
                .thenReturn(Optional.of(config(CondicionIva.MONOTRIBUTO)));
        when(wsaaService.getCredentials(any(), eq("wsfe"))).thenReturn(creds);
        when(wsfeGateway.consultarComprobante(anyString(), eq(creds), eq(20111111112L), eq(1), eq(11), eq(11L)))
                .thenReturn(Optional.empty());
        var captor = org.mockito.ArgumentCaptor.forClass(ArcaWsfeGateway.ComprobanteRequest.class);
        when(wsfeGateway.solicitarCae(anyString(), eq(creds), captor.capture()))
                .thenReturn(new ArcaWsfeGateway.CaeResult(true, "CAE-OK", LocalDate.of(2026, 7, 1), 11L, null));
        when(qrGenerator.buildQrUrl(any(), anyLong(), anyInt(), anyInt(), anyLong(), any(), anyInt(), anyLong(), anyString()))
                .thenReturn("http://qr");

        service.emitir(invoiceId);

        assertThat(invoice.getStatus()).isEqualTo(ArcaInvoiceStatus.AUTHORIZED);
        assertThat(captor.getValue().cbteNumero()).isEqualTo(11L);
        verify(wsfeGateway, never()).consultarUltimoComprobante(anyString(), any(), anyLong(), anyInt(), anyInt());
    }

    @Test
    void emitirMarksFailedWhenArcaRejects() {
        when(fiscalConfigRepository.findByTenantId(tenantId))
                .thenReturn(Optional.of(config(CondicionIva.MONOTRIBUTO)));
        when(wsaaService.getCredentials(any(), eq("wsfe"))).thenReturn(creds);
        when(wsfeGateway.consultarUltimoComprobante(anyString(), any(), anyLong(), anyInt(), anyInt()))
                .thenReturn(0L);
        when(wsfeGateway.solicitarCae(anyString(), any(), any()))
                .thenReturn(new ArcaWsfeGateway.CaeResult(false, null, null, 1, "[10016] error de datos"));

        service.emitir(invoiceId);

        assertThat(invoice.getStatus()).isEqualTo(ArcaInvoiceStatus.FAILED);
        assertThat(invoice.getErrorMessage()).contains("10016");
        assertThat(invoice.getIntentos()).isEqualTo(1);
    }

    @Test
    void emitirMarksFailedWhenNoFiscalConfig() {
        when(fiscalConfigRepository.findByTenantId(tenantId)).thenReturn(Optional.empty());

        service.emitir(invoiceId);

        assertThat(invoice.getStatus()).isEqualTo(ArcaInvoiceStatus.FAILED);
        assertThat(invoice.getErrorMessage()).contains("configuración fiscal");
        verifyNoInteractions(wsaaService);
    }

    @Test
    void emitirMarksFailedOnException() {
        when(fiscalConfigRepository.findByTenantId(tenantId))
                .thenReturn(Optional.of(config(CondicionIva.MONOTRIBUTO)));
        when(wsaaService.getCredentials(any(), eq("wsfe"))).thenThrow(new RuntimeException("WSAA caído"));

        service.emitir(invoiceId);

        assertThat(invoice.getStatus()).isEqualTo(ArcaInvoiceStatus.FAILED);
        assertThat(invoice.getErrorMessage()).contains("WSAA caído");
    }

    @Test
    void emitirMarksRetryableOnTransientFailureWithoutBurningBudget() {
        when(fiscalConfigRepository.findByTenantId(tenantId))
                .thenReturn(Optional.of(config(CondicionIva.MONOTRIBUTO)));
        when(wsaaService.getCredentials(any(), eq("wsfe")))
                .thenThrow(new ArcaTransientException("El WSAA de ARCA respondió 500: alreadyAuthenticated"));

        service.emitir(invoiceId);

        // Transitorio: sigue PENDING para reintentar y NO incrementa el contador de intentos.
        assertThat(invoice.getStatus()).isEqualTo(ArcaInvoiceStatus.PENDING);
        assertThat(invoice.getIntentos()).isZero();
        assertThat(invoice.getErrorMessage()).contains("alreadyAuthenticated");
    }

    @Test
    void emitirDoesNothingWhenInvoiceMissing() {
        when(invoiceRepository.findById(invoiceId)).thenReturn(Optional.empty());
        service.emitir(invoiceId);
        verifyNoInteractions(wsaaService, wsfeGateway);
    }

    @Test
    void consultarEnArcaReturnsExistingApprovedComprobante() {
        invoice.marcarEmitiendo(11, 1, 99, 0L,
                new BigDecimal("121.00"), BigDecimal.ZERO, new BigDecimal("121.00"), 11L, LocalDate.now());
        when(invoiceRepository.findByIdAndTenantId(invoiceId, tenantId))
                .thenReturn(Optional.of(invoice));
        when(fiscalConfigRepository.findByTenantId(tenantId))
                .thenReturn(Optional.of(config(CondicionIva.MONOTRIBUTO)));
        when(wsaaService.getCredentials(any(), eq("wsfe"))).thenReturn(creds);
        when(wsfeGateway.consultarComprobante(anyString(), eq(creds), eq(20111111112L), eq(1), eq(11), eq(11L)))
                .thenReturn(Optional.of(new ArcaWsfeGateway.CaeResult(
                        true, "CAE-CHECK", LocalDate.of(2026, 7, 1), 11L, null)));

        ArcaComprobanteCheckResponse response = service.consultarEnArca(tenantId, invoiceId);

        assertThat(response.environment()).isEqualTo(ArcaEnvironment.HOMOLOGACION);
        assertThat(response.existeEnArca()).isTrue();
        assertThat(response.aprobado()).isTrue();
        assertThat(response.cae()).isEqualTo("CAE-CHECK");
    }

    @Test
    void consultarEnArcaReturnsNotFoundWhenArcaHasNoRecord() {
        invoice.marcarEmitiendo(11, 1, 99, 0L,
                new BigDecimal("121.00"), BigDecimal.ZERO, new BigDecimal("121.00"), 11L, LocalDate.now());
        when(invoiceRepository.findByIdAndTenantId(invoiceId, tenantId))
                .thenReturn(Optional.of(invoice));
        when(fiscalConfigRepository.findByTenantId(tenantId))
                .thenReturn(Optional.of(config(CondicionIva.MONOTRIBUTO)));
        when(wsaaService.getCredentials(any(), eq("wsfe"))).thenReturn(creds);
        when(wsfeGateway.consultarComprobante(anyString(), eq(creds), eq(20111111112L), eq(1), eq(11), eq(11L)))
                .thenReturn(Optional.empty());

        ArcaComprobanteCheckResponse response = service.consultarEnArca(tenantId, invoiceId);

        assertThat(response.existeEnArca()).isFalse();
        assertThat(response.mensaje()).contains("HOMOLOGACION");
    }

    @Test
    void consultarEnArcaFailsWhenNotYetNumbered() {
        when(invoiceRepository.findByIdAndTenantId(invoiceId, tenantId))
                .thenReturn(Optional.of(invoice));

        assertThatThrownBy(() -> service.consultarEnArca(tenantId, invoiceId))
                .isInstanceOf(ArcaBusinessException.class)
                .hasMessageContaining("numerado");
        verifyNoInteractions(wsaaService, wsfeGateway);
    }

    @Test
    void consultarEnArcaThrowsNotFoundForOtherTenant() {
        when(invoiceRepository.findByIdAndTenantId(invoiceId, tenantId))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.consultarEnArca(tenantId, invoiceId))
                .isInstanceOf(ArcaResourceNotFoundException.class);
    }

    @Test
    void procesarPendientesEmitsEachCandidateInvoice() {
        UUID otherId = UUID.randomUUID();
        ArcaProperties properties = new ArcaProperties();
        when(invoiceRepository.findByStatusInAndIntentosLessThan(anyList(), eq(properties.getMaxEmissionAttempts())))
                .thenReturn(java.util.List.of(invoice, ArcaInvoice.builder().id(otherId).tenantId(tenantId)
                        .externalReference(externalReference).importeTotal(BigDecimal.TEN).build()));
        when(invoiceRepository.findById(otherId)).thenReturn(Optional.empty());

        // invoice.getId() es null (no seteado por el builder en este test); igual ejercitamos el
        // bucle de procesarPendientes contando cuántos ids devuelve el repositorio.
        int procesados = service.procesarPendientes();

        assertThat(procesados).isEqualTo(2);
    }

    @Test
    void calcularDatosFiscalesResponsableInscriptoDiscriminatesIva() {
        ArcaInvoiceService.DatosFiscales datos = service.calcularDatosFiscales(
                CondicionIva.RESPONSABLE_INSCRIPTO, new BigDecimal("121.00"), ArcaInvoiceDocumentType.FACTURA);

        assertThat(datos.cbteTipo()).isEqualTo(6);
        assertThat(datos.neto()).isEqualByComparingTo("100.00");
        assertThat(datos.iva()).isEqualByComparingTo("21.00");
        assertThat(datos.ivaAlicuotaId()).isEqualTo(5);
    }

    @Test
    void calcularDatosFiscalesMonotributoHasNoIva() {
        ArcaInvoiceService.DatosFiscales datos = service.calcularDatosFiscales(
                CondicionIva.MONOTRIBUTO, new BigDecimal("100.00"), ArcaInvoiceDocumentType.FACTURA);

        assertThat(datos.cbteTipo()).isEqualTo(11);
        assertThat(datos.neto()).isEqualByComparingTo("100.00");
        assertThat(datos.iva()).isEqualByComparingTo("0.00");
        assertThat(datos.ivaAlicuotaId()).isNull();
    }

    @Test
    void calcularDatosFiscalesNotaCreditoUsesCreditNoteTypes() {
        assertThat(service.calcularDatosFiscales(
                CondicionIva.MONOTRIBUTO, new BigDecimal("100.00"), ArcaInvoiceDocumentType.NOTA_CREDITO)
                .cbteTipo()).isEqualTo(13);
        assertThat(service.calcularDatosFiscales(
                CondicionIva.RESPONSABLE_INSCRIPTO, new BigDecimal("121.00"), ArcaInvoiceDocumentType.NOTA_CREDITO)
                .cbteTipo()).isEqualTo(8);
    }
}
