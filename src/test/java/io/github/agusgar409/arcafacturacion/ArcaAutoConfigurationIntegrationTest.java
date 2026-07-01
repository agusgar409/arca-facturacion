package io.github.agusgar409.arcafacturacion;

import io.github.agusgar409.arcafacturacion.model.ArcaFiscalConfig;
import io.github.agusgar409.arcafacturacion.model.enums.ArcaEnvironment;
import io.github.agusgar409.arcafacturacion.model.enums.CondicionIva;
import io.github.agusgar409.arcafacturacion.repository.ArcaFiscalConfigRepository;
import io.github.agusgar409.arcafacturacion.repository.ArcaInvoiceRepository;
import io.github.agusgar409.arcafacturacion.service.ArcaFiscalConfigService;
import io.github.agusgar409.arcafacturacion.service.ArcaInvoiceService;
import io.github.agusgar409.arcafacturacion.service.dto.ArcaFiscalConfigResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifica que la auto-configuración de la librería levanta correctamente cuando se agrega como
 * dependencia a una app Spring Boot cualquiera: entidades/repositorios JPA registrados, el
 * convertidor de cifrado resuelto vía inyección de Spring dentro de Hibernate, y los servicios
 * principales disponibles para autowire.
 */
@SpringBootTest(classes = ArcaFacturacionTestApplication.class)
@Transactional
class ArcaAutoConfigurationIntegrationTest {

    @Autowired
    private ArcaFiscalConfigRepository fiscalConfigRepository;

    @Autowired
    private ArcaInvoiceRepository invoiceRepository;

    @Autowired
    private ArcaFiscalConfigService fiscalConfigService;

    @Autowired
    private ArcaInvoiceService invoiceService;

    @Test
    void contextLoadsWithAllExpectedBeans() {
        assertThat(fiscalConfigRepository).isNotNull();
        assertThat(invoiceRepository).isNotNull();
        assertThat(fiscalConfigService).isNotNull();
        assertThat(invoiceService).isNotNull();
    }

    @Test
    void fiscalConfigRoundTripsThroughEncryptedConverter() {
        UUID tenantId = UUID.randomUUID();
        ArcaFiscalConfig config = ArcaFiscalConfig.builder()
                .tenantId(tenantId)
                .cuit("20111111112")
                .condicionIva(CondicionIva.MONOTRIBUTO)
                .puntoVenta(1)
                .certificatePem("-----BEGIN CERTIFICATE-----\nFAKE\n-----END CERTIFICATE-----")
                .privateKeyPem("-----BEGIN PRIVATE KEY-----\nFAKE\n-----END PRIVATE KEY-----")
                .environment(ArcaEnvironment.HOMOLOGACION)
                .build();

        fiscalConfigRepository.saveAndFlush(config);
        fiscalConfigRepository.flush();

        ArcaFiscalConfig reloaded = fiscalConfigRepository.findByTenantId(tenantId).orElseThrow();
        assertThat(reloaded.getCertificatePem())
                .isEqualTo("-----BEGIN CERTIFICATE-----\nFAKE\n-----END CERTIFICATE-----");
        assertThat(reloaded.getPrivateKeyPem())
                .isEqualTo("-----BEGIN PRIVATE KEY-----\nFAKE\n-----END PRIVATE KEY-----");
    }

    @Test
    void fiscalConfigServiceUpsertIsScopedByTenant() {
        UUID tenantId = UUID.randomUUID();
        ArcaFiscalConfigResponse before = fiscalConfigService.getConfig(tenantId);
        assertThat(before.configured()).isFalse();

        var request = new io.github.agusgar409.arcafacturacion.service.dto.ArcaFiscalConfigRequest(
                "20111111112", CondicionIva.RESPONSABLE_INSCRIPTO, 3,
                "cert-pem", "key-pem", ArcaEnvironment.HOMOLOGACION);
        ArcaFiscalConfigResponse after = fiscalConfigService.upsertConfig(tenantId, request);

        assertThat(after.configured()).isTrue();
        assertThat(after.hasCredentials()).isTrue();
        assertThat(after.cuit()).isEqualTo("20111111112");
    }
}
