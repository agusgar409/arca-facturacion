package io.github.agusgar409.arcafacturacion.service;

import io.github.agusgar409.arcafacturacion.exception.ArcaBusinessException;
import io.github.agusgar409.arcafacturacion.model.ArcaFiscalConfig;
import io.github.agusgar409.arcafacturacion.repository.ArcaFiscalConfigRepository;
import io.github.agusgar409.arcafacturacion.service.dto.ArcaFiscalConfigRequest;
import io.github.agusgar409.arcafacturacion.service.dto.ArcaFiscalConfigResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Gestiona la configuración fiscal de ARCA de cada tenant (datos y credenciales que el host carga
 * desde su propio panel de administración).
 *
 * <p>El certificado y la clave privada se reciben en claro y se cifran en reposo
 * automáticamente al persistir (ver {@link ArcaFiscalConfig}). Las lecturas nunca los
 * exponen: {@link ArcaFiscalConfigResponse} solo informa metadatos.</p>
 */
@Service
@Transactional
public class ArcaFiscalConfigService {

    private final ArcaFiscalConfigRepository fiscalConfigRepository;

    public ArcaFiscalConfigService(ArcaFiscalConfigRepository fiscalConfigRepository) {
        this.fiscalConfigRepository = fiscalConfigRepository;
    }

    /** Devuelve el estado de la configuración fiscal del tenant (sin exponer credenciales). */
    @Transactional(readOnly = true)
    public ArcaFiscalConfigResponse getConfig(UUID tenantId) {
        return fiscalConfigRepository.findByTenantId(tenantId)
                .map(ArcaFiscalConfigResponse::of)
                .orElseGet(ArcaFiscalConfigResponse::notConfigured);
    }

    /**
     * Crea o actualiza la configuración fiscal del tenant (upsert 1:1).
     *
     * @return el estado resultante (sin credenciales)
     */
    public ArcaFiscalConfigResponse upsertConfig(UUID tenantId, ArcaFiscalConfigRequest request) {
        ArcaFiscalConfig config = fiscalConfigRepository.findByTenantId(tenantId)
                .orElse(null);

        boolean certProvided = request.certificatePem() != null && !request.certificatePem().isBlank();
        boolean keyProvided = request.privateKeyPem() != null && !request.privateKeyPem().isBlank();

        if (config == null) {
            // Alta inicial: certificado y clave son obligatorios.
            if (!certProvided || !keyProvided) {
                throw new ArcaBusinessException(
                        "Para configurar ARCA por primera vez hay que cargar el certificado y la clave privada");
            }
            config = ArcaFiscalConfig.builder()
                    .tenantId(tenantId)
                    .cuit(request.cuit())
                    .condicionIva(request.condicionIva())
                    .puntoVenta(request.puntoVenta())
                    .certificatePem(request.certificatePem())
                    .privateKeyPem(request.privateKeyPem())
                    .environment(request.environment())
                    .build();
        } else {
            // Actualización: si no se reenvían credenciales, se conservan las existentes.
            String certificate = certProvided ? request.certificatePem() : config.getCertificatePem();
            String privateKey = keyProvided ? request.privateKeyPem() : config.getPrivateKeyPem();
            config.actualizar(
                    request.cuit(),
                    request.condicionIva(),
                    request.puntoVenta(),
                    certificate,
                    privateKey,
                    request.environment());
        }

        ArcaFiscalConfig saved = fiscalConfigRepository.save(config);
        return ArcaFiscalConfigResponse.of(saved);
    }
}
