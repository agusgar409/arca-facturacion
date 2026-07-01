package io.github.agusgar409.arcafacturacion.service.dto;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Datos que el host provee para generar la factura ({@code PENDING}) de un hecho de negocio propio
 * (p. ej. un pago aprobado). La librería no conoce ni valida {@code externalReference}: es un
 * identificador opaco que el host reusa luego para consultar sus comprobantes
 * ({@link io.github.agusgar409.arcafacturacion.service.ArcaInvoiceService#getComprobantesByExternalReference}).
 *
 * @param tenantId          identificador del tenant (restaurante/comercio/cuenta) dueño del comprobante
 * @param externalReference referencia opaca al hecho de negocio del host que origina la factura
 * @param importeTotal      importe total a facturar (se asume IVA incluido)
 */
public record CrearComprobanteRequest(UUID tenantId, UUID externalReference, BigDecimal importeTotal) {
}
