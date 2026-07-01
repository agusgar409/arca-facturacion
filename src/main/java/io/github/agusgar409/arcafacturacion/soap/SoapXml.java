package io.github.agusgar409.arcafacturacion.soap;

import io.github.agusgar409.arcafacturacion.exception.ArcaBusinessException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

/**
 * Utilidades mínimas para parsear y leer las respuestas XML/SOAP de ARCA.
 *
 * <p>Se usa DOM con el parser endurecido contra XXE (sin DOCTYPE ni entidades externas),
 * ya que las respuestas provienen de un servicio externo.</p>
 */
final class SoapXml {

    /**
     * Tope de tamaño de la respuesta a parsear. Las respuestas SOAP de ARCA son chicas; un cuerpo
     * mucho mayor suele ser un error de gateway (HTML enorme) y no conviene cargarlo entero en memoria.
     */
    private static final int MAX_RESPONSE_BYTES = 512 * 1024;

    private SoapXml() {
    }

    /** Parsea un XML a {@link Document} con un parser seguro (sin XXE) y acotado en tamaño. */
    static Document parse(String xml) {
        if (xml != null && xml.length() > MAX_RESPONSE_BYTES) {
            throw new ArcaTransientException(
                    "La respuesta de ARCA excede el tamaño máximo permitido (" + MAX_RESPONSE_BYTES + " bytes)");
        }
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setExpandEntityReferences(false);
            factory.setNamespaceAware(false);
            DocumentBuilder builder = factory.newDocumentBuilder();
            return builder.parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new ArcaBusinessException("No se pudo parsear la respuesta XML de ARCA: " + e.getMessage());
        }
    }

    /**
     * Devuelve el texto del primer elemento con el nombre local dado, o {@code null} si no existe.
     * Ignora el prefijo de namespace (busca por nombre simple).
     */
    static String firstText(Document doc, String tagName) {
        NodeList nodes = doc.getElementsByTagName(tagName);
        if (nodes.getLength() == 0) {
            // Reintento ignorando prefijos de namespace (p. ej. "ns:tag").
            return firstTextAnyNs(doc.getDocumentElement(), tagName);
        }
        return nodes.item(0).getTextContent();
    }

    /** Igual que {@link #firstText}, pero lanza si el elemento no está presente. */
    static String requireText(Document doc, String tagName) {
        String value = firstText(doc, tagName);
        if (value == null) {
            throw new ArcaBusinessException("La respuesta de ARCA no contiene el campo esperado: " + tagName);
        }
        return value;
    }

    private static String firstTextAnyNs(Element root, String localName) {
        if (root == null) {
            return null;
        }
        NodeList all = root.getElementsByTagName("*");
        for (int i = 0; i < all.getLength(); i++) {
            Element el = (Element) all.item(i);
            String name = el.getLocalName() != null ? el.getLocalName() : el.getNodeName();
            int colon = name.indexOf(':');
            if (colon >= 0) {
                name = name.substring(colon + 1);
            }
            if (name.equals(localName)) {
                return el.getTextContent();
            }
        }
        return null;
    }
}
