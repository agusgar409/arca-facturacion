package io.github.agusgar409.arcafacturacion.service.dto;

import io.github.agusgar409.arcafacturacion.model.ArcaFiscalConfig;
import io.github.agusgar409.arcafacturacion.model.enums.ArcaEnvironment;
import io.github.agusgar409.arcafacturacion.model.enums.CondicionIva;

import java.time.LocalDateTime;

/**
 * Estado de la configuración fiscal de ARCA de un tenant.
 *
 * <p>Nunca expone el certificado ni la clave privada; solo informa si ya hay
 * credenciales cargadas ({@code hasCredentials}) junto con los datos no sensibles.</p>
 *
 * @param configured     {@code true} si el tenant ya cargó su configuración fiscal
 * @param cuit           CUIT del emisor; {@code null} si no está configurado
 * @param condicionIva   condición frente al IVA; {@code null} si no está configurado
 * @param puntoVenta     punto de venta; {@code null} si no está configurado
 * @param environment    entorno de ARCA; {@code null} si no está configurado
 * @param hasCredentials {@code true} si hay certificado y clave cargados
 * @param updatedAt      última actualización; {@code null} si no está configurado
 */
public record ArcaFiscalConfigResponse(
        boolean configured,
        String cuit,
        CondicionIva condicionIva,
        Integer puntoVenta,
        ArcaEnvironment environment,
        boolean hasCredentials,
        LocalDateTime updatedAt
) {

    /** Respuesta para un tenant que aún no cargó su configuración fiscal. */
    public static ArcaFiscalConfigResponse notConfigured() {
        return new ArcaFiscalConfigResponse(false, null, null, null, null, false, null);
    }

    /** Construye la respuesta a partir de la entidad, omitiendo las credenciales sensibles. */
    public static ArcaFiscalConfigResponse of(ArcaFiscalConfig config) {
        boolean hasCredentials = config.getCertificatePem() != null && !config.getCertificatePem().isBlank()
                && config.getPrivateKeyPem() != null && !config.getPrivateKeyPem().isBlank();
        return new ArcaFiscalConfigResponse(
                true,
                config.getCuit(),
                config.getCondicionIva(),
                config.getPuntoVenta(),
                config.getEnvironment(),
                hasCredentials,
                config.getUpdatedAt() != null ? config.getUpdatedAt() : config.getCreatedAt()
        );
    }
}
