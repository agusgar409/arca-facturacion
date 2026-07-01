package io.github.agusgar409.arcafacturacion.soap;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;

/**
 * Cliente del WSFEv1 (facturación electrónica) de ARCA.
 *
 * <p>Abstrae las llamadas SOAP necesarias para emitir un comprobante: consultar el último número
 * autorizado (para numerar), solicitar el CAE y consultar un comprobante puntual (para recuperar
 * un CAE ya otorgado). La interfaz permite mockear ARCA en los tests; la implementación real hace
 * los POST HTTP.</p>
 */
public interface ArcaWsfeGateway {

    /**
     * {@code FECompUltimoAutorizado}: devuelve el número del último comprobante autorizado para
     * el punto de venta y tipo dados. El próximo a emitir es este valor + 1.
     *
     * @return último número autorizado (0 si todavía no hay ninguno)
     */
    long consultarUltimoComprobante(String wsfeUrl, ArcaCredentials creds,
                                    long cuit, int puntoVenta, int cbteTipo);

    /**
     * {@code FECAESolicitar}: solicita el CAE para un comprobante.
     *
     * @return resultado con el CAE y su vencimiento, o el detalle del rechazo
     */
    CaeResult solicitarCae(String wsfeUrl, ArcaCredentials creds, ComprobanteRequest request);

    /**
     * {@code FECompConsultar}: consulta un comprobante puntual ya emitido para recuperar su estado
     * y CAE. Se usa para la recuperación idempotente: si una corrida previa reservó el número y pidió
     * el CAE pero no llegó a persistir el resultado, esta consulta detecta si ARCA igual lo autorizó.
     *
     * @return el resultado del comprobante si existe en ARCA; {@link Optional#empty()} si ARCA
     *         informa que no existe (entonces el número sigue libre para reusarse)
     */
    Optional<CaeResult> consultarComprobante(String wsfeUrl, ArcaCredentials creds,
                                             long cuit, int puntoVenta, int cbteTipo, long cbteNumero);

    /**
     * Datos de un comprobante a autorizar.
     *
     * @param cuit                   CUIT del emisor
     * @param puntoVenta             punto de venta
     * @param cbteTipo               tipo de comprobante (código ARCA)
     * @param concepto               1=productos, 2=servicios, 3=ambos
     * @param docTipo                tipo de doc del receptor (99=consumidor final, 80=CUIT, 96=DNI)
     * @param docNro                 número de doc del receptor (0 para consumidor final)
     * @param cbteNumero             número de comprobante a emitir
     * @param cbteFecha              fecha del comprobante
     * @param impTotal               importe total
     * @param impNeto                importe neto gravado
     * @param impIva                 importe de IVA
     * @param condicionIvaReceptorId condición frente al IVA del receptor (código ARCA)
     * @param ivaAlicuotaId          id de alícuota de IVA ({@code null} si no se discrimina IVA)
     * @param comprobanteAsociado    comprobante que reversa (solo en notas de crédito; {@code null} en facturas)
     */
    record ComprobanteRequest(
            long cuit,
            int puntoVenta,
            int cbteTipo,
            int concepto,
            int docTipo,
            long docNro,
            long cbteNumero,
            LocalDate cbteFecha,
            BigDecimal impTotal,
            BigDecimal impNeto,
            BigDecimal impIva,
            int condicionIvaReceptorId,
            Integer ivaAlicuotaId,
            ComprobanteAsociado comprobanteAsociado
    ) {}

    /**
     * Referencia a un comprobante asociado (bloque {@code CbtesAsoc}), usada en notas de crédito.
     *
     * @param tipo       tipo del comprobante original (código ARCA)
     * @param puntoVenta punto de venta del original
     * @param numero     número del original
     */
    record ComprobanteAsociado(int tipo, int puntoVenta, long numero) {}

    /**
     * Resultado de la solicitud de CAE.
     *
     * @param aprobado        {@code true} si ARCA aprobó el comprobante
     * @param cae             código de autorización (si fue aprobado)
     * @param caeVencimiento  vencimiento del CAE (si fue aprobado)
     * @param cbteNumero      número de comprobante autorizado
     * @param mensaje         detalle de errores/observaciones (si los hubo)
     */
    record CaeResult(
            boolean aprobado,
            String cae,
            LocalDate caeVencimiento,
            long cbteNumero,
            String mensaje
    ) {}
}
