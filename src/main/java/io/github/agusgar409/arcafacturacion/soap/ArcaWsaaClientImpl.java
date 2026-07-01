package io.github.agusgar409.arcafacturacion.soap;

import io.github.agusgar409.arcafacturacion.exception.ArcaBusinessException;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * Implementación HTTP del cliente WSAA: arma el sobre SOAP de {@code loginCms},
 * lo envía y devuelve el XML del {@code loginTicketResponse}.
 */
@Component
public class ArcaWsaaClientImpl implements ArcaWsaaClient {

    private static final String SOAP_TEMPLATE = """
            <soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/" \
            xmlns:wsaa="http://wsaa.view.sua.dvadac.desein.afip.gov">
              <soapenv:Header/>
              <soapenv:Body>
                <wsaa:loginCms>
                  <wsaa:in0>%s</wsaa:in0>
                </wsaa:loginCms>
              </soapenv:Body>
            </soapenv:Envelope>""";

    private final HttpClient httpClient;

    public ArcaWsaaClientImpl(HttpClient arcaHttpClient) {
        this.httpClient = arcaHttpClient;
    }

    @Override
    public String loginCms(String wsaaUrl, String cmsBase64) {
        String body = SOAP_TEMPLATE.formatted(cmsBase64);
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(wsaaUrl))
                    .timeout(Duration.ofSeconds(30))
                    .header("Content-Type", "text/xml; charset=utf-8")
                    .header("SOAPAction", "")
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> response =
                    httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

            if (response.statusCode() != 200) {
                throw new ArcaTransientException(
                        "El WSAA de ARCA respondió " + response.statusCode() + ": " + resumen(response.body()));
            }

            Document doc = SoapXml.parse(response.body());
            // Un fault SOAP es transitorio: TA aún vigente (alreadyAuthenticated), WSAA caído, etc.
            String fault = SoapXml.firstText(doc, "faultstring");
            if (fault != null && !fault.isBlank()) {
                throw new ArcaTransientException("El WSAA de ARCA rechazó la autenticación: " + fault.trim());
            }
            return SoapXml.requireText(doc, "loginCmsReturn");
        } catch (ArcaTransientException | ArcaBusinessException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ArcaTransientException("La autenticación con ARCA fue interrumpida");
        } catch (Exception e) {
            throw new ArcaTransientException("No se pudo contactar al WSAA de ARCA: " + e.getMessage(), e);
        }
    }

    private String resumen(String body) {
        if (body == null) {
            return "(sin cuerpo)";
        }
        return body.length() > 300 ? body.substring(0, 300) + "…" : body;
    }
}
