package io.github.agusgar409.arcafacturacion.service.dto;

import io.github.agusgar409.arcafacturacion.model.enums.ArcaEnvironment;
import io.github.agusgar409.arcafacturacion.soap.ArcaWsfeGateway;

import java.time.LocalDate;
import java.util.Optional;

/**
 * Resultado de consultar en vivo un comprobante contra ARCA ({@code FECompConsultar}), sin
 * depender de la página pública de ARCA (que solo reconoce comprobantes en ambiente PRODUCCION).
 *
 * @param environment    ambiente consultado (HOMOLOGACION o PRODUCCION), según la config fiscal
 *                       del tenant
 * @param existeEnArca   {@code true} si ARCA tiene registro de este comprobante
 * @param aprobado       {@code true} si ARCA lo tiene aprobado (irrelevante si no existe)
 * @param cae            CAE informado por ARCA (si existe)
 * @param caeVencimiento vencimiento del CAE (si existe)
 * @param mensaje        observaciones de ARCA, o una explicación si no se encontró
 */
public record ArcaComprobanteCheckResponse(
        ArcaEnvironment environment,
        boolean existeEnArca,
        boolean aprobado,
        String cae,
        LocalDate caeVencimiento,
        String mensaje
) {
    public static ArcaComprobanteCheckResponse of(
            ArcaEnvironment environment, Optional<ArcaWsfeGateway.CaeResult> result) {
        if (result.isEmpty()) {
            return new ArcaComprobanteCheckResponse(environment, false, false, null, null,
                    "ARCA no encontró este comprobante en el ambiente " + environment
                            + ". Si estás probando en HOMOLOGACION, la página pública de ARCA"
                            + " (servicioscf.afip.gob.ar) nunca lo va a reconocer: solo consulta producción.");
        }
        ArcaWsfeGateway.CaeResult r = result.get();
        return new ArcaComprobanteCheckResponse(
                environment, true, r.aprobado(), r.cae(), r.caeVencimiento(), r.mensaje());
    }
}
