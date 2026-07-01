package io.github.agusgar409.arcafacturacion.exception;

/** El recurso solicitado (comprobante, configuración fiscal) no existe o no pertenece al tenant. */
public class ArcaResourceNotFoundException extends RuntimeException {

    public ArcaResourceNotFoundException(String message) {
        super(message);
    }
}
