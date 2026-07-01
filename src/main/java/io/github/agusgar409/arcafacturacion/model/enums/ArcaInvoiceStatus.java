package io.github.agusgar409.arcafacturacion.model.enums;

/**
 * Estado del ciclo de vida de un comprobante electrónico frente a ARCA.
 *
 * <ul>
 *   <li>{@code PENDING}    — creado por el host tras confirmar el hecho que factura; aún no se
 *                            solicitó el CAE.</li>
 *   <li>{@code EMITTING}   — ya se reservó el número de comprobante y se está (o se intentó)
 *                            solicitar el CAE a ARCA, pero todavía no se confirmó el resultado.
 *                            Se recupera consultando a ARCA por ese número
 *                            ({@code FECompConsultar}) para no perder un CAE ya otorgado ni
 *                            saltear números.</li>
 *   <li>{@code AUTHORIZED} — ARCA otorgó el CAE; el comprobante es válido.</li>
 *   <li>{@code FAILED}     — la solicitud falló (error de ARCA o de red). Se reintenta
 *                            hasta el máximo configurado.</li>
 * </ul>
 */
public enum ArcaInvoiceStatus {
    PENDING,
    EMITTING,
    AUTHORIZED,
    FAILED
}
