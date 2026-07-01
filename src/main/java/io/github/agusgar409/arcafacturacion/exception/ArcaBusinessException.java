package io.github.agusgar409.arcafacturacion.exception;

/**
 * Error de negocio permanente (datos/configuración inválidos, rechazo definitivo de ARCA).
 * No se reintenta automáticamente — a diferencia de una falla transitoria de ARCA.
 */
public class ArcaBusinessException extends RuntimeException {

    public ArcaBusinessException(String message) {
        super(message);
    }

    public ArcaBusinessException(String message, Throwable cause) {
        super(message, cause);
    }
}
