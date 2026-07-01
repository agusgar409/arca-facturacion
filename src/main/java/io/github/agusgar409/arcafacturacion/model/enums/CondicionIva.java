package io.github.agusgar409.arcafacturacion.model.enums;

/**
 * Condición del emisor frente al IVA. Determina el tipo de comprobante a emitir
 * y cómo se desglosa el importe:
 *
 * <ul>
 *   <li>{@code MONOTRIBUTO}          → Factura C: no discrimina IVA ({@code ImpIVA = 0},
 *       {@code ImpTotal = ImpNeto}).</li>
 *   <li>{@code RESPONSABLE_INSCRIPTO} → Factura B/C según el receptor, con IVA discriminado
 *       (alícuota general 21%).</li>
 *   <li>{@code EXENTO}               → Factura C sin IVA (operaciones exentas).</li>
 * </ul>
 */
public enum CondicionIva {
    MONOTRIBUTO,
    RESPONSABLE_INSCRIPTO,
    EXENTO
}
