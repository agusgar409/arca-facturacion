package io.github.agusgar409.arcafacturacion.soap;

/**
 * Cliente del WSAA (Web Service de Autenticación y Autorización) de ARCA.
 *
 * <p>Abstrae la llamada SOAP a {@code loginCms} para que el servicio de autenticación
 * sea testeable sin red. La implementación real hace el POST HTTP; los tests la mockean.</p>
 */
public interface ArcaWsaaClient {

    /**
     * Invoca {@code loginCms} con el CMS firmado y devuelve el XML del
     * {@code loginTicketResponse} (el contenido de {@code loginCmsReturn}).
     *
     * @param wsaaUrl   URL del WSAA (homologación o producción)
     * @param cmsBase64 TRA firmado en CMS/PKCS#7 codificado en Base64
     * @return el XML del {@code loginTicketResponse} devuelto por ARCA
     */
    String loginCms(String wsaaUrl, String cmsBase64);
}
