package io.github.agusgar409.arcafacturacion.model.enums;

/**
 * Tipo de documento que representa un comprobante ARCA.
 *
 * <ul>
 *   <li>{@code FACTURA}       — comprobante de venta emitido por el hecho que factura.</li>
 *   <li>{@code NOTA_CREDITO}  — reversa total o parcial de una factura (devolución/anulación);
 *       referencia al comprobante original vía {@code comprobanteAsociado}.</li>
 * </ul>
 */
public enum ArcaInvoiceDocumentType {
    FACTURA,
    NOTA_CREDITO
}
