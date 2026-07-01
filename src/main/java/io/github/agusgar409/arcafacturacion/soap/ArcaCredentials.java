package io.github.agusgar409.arcafacturacion.soap;

/**
 * Credenciales del Ticket de Acceso (TA) de ARCA, necesarias para invocar los
 * métodos del WSFE.
 *
 * @param token token del TA
 * @param sign  firma del TA
 */
public record ArcaCredentials(String token, String sign) {
}
