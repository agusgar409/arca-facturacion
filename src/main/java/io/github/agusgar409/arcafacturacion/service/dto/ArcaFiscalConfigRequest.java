package io.github.agusgar409.arcafacturacion.service.dto;

import io.github.agusgar409.arcafacturacion.model.enums.ArcaEnvironment;
import io.github.agusgar409.arcafacturacion.model.enums.CondicionIva;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * Datos fiscales de ARCA que el host carga para un tenant.
 *
 * <p>El certificado y la clave privada son opcionales en una actualización: si llegan
 * vacíos, se conservan los ya guardados (nunca se devuelven al host por seguridad).
 * En el alta inicial son obligatorios; esa validación vive en el servicio.</p>
 *
 * @param cuit           CUIT del emisor, 11 dígitos sin guiones
 * @param condicionIva   condición frente al IVA (define tipo de comprobante y desglose)
 * @param puntoVenta     punto de venta habilitado para web services
 * @param certificatePem certificado X.509 en formato PEM (opcional al actualizar)
 * @param privateKeyPem  clave privada en formato PEM (opcional al actualizar)
 * @param environment    entorno de ARCA (homologación o producción)
 */
public record ArcaFiscalConfigRequest(
        @NotBlank @Pattern(regexp = "\\d{11}", message = "El CUIT debe tener 11 dígitos sin guiones") String cuit,
        @NotNull CondicionIva condicionIva,
        @NotNull @Min(1) Integer puntoVenta,
        String certificatePem,
        String privateKeyPem,
        @NotNull ArcaEnvironment environment
) {}
