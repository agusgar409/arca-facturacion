package io.github.agusgar409.arcafacturacion.soap;

/**
 * Marcador de un fallo <strong>transitorio</strong> al hablar con ARCA (red caída, timeout,
 * respuesta 5xx, SOAP fault, o errores de operación del WSFE como token inválido/sistema no
 * disponible). ARCA se cae con frecuencia, así que estos fallos <em>no</em> deben consumir el
 * tope de reintentos definitivos del comprobante: se reintenta en la próxima corrida.
 *
 * <p>Se distingue del rechazo <em>definitivo</em> de un comprobante (ARCA lo procesa y lo rechaza
 * por datos: {@code Resultado != A} con observaciones), que sí cuenta como intento fallido.</p>
 */
public class ArcaTransientException extends RuntimeException {

    public ArcaTransientException(String message) {
        super(message);
    }

    public ArcaTransientException(String message, Throwable cause) {
        super(message, cause);
    }
}
