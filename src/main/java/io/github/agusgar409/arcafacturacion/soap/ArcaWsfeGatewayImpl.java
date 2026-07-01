package io.github.agusgar409.arcafacturacion.soap;

import io.github.agusgar409.arcafacturacion.exception.ArcaBusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Optional;
import java.util.Set;

/**
 * Implementación HTTP del {@link ArcaWsfeGateway}: arma los sobres SOAP de
 * {@code FECompUltimoAutorizado}, {@code FECAESolicitar} y {@code FECompConsultar}, los envía y
 * parsea las respuestas.
 */
@Component
public class ArcaWsfeGatewayImpl implements ArcaWsfeGateway {

    private static final Logger log = LoggerFactory.getLogger(ArcaWsfeGatewayImpl.class);

    private static final String NS = "http://ar.gov.afip.dif.FEV1/";
    private static final DateTimeFormatter CBTE_FMT = DateTimeFormatter.ofPattern("yyyyMMdd");

    /**
     * Códigos de {@code <Errors>} del WSFEv1 que tratamos como transitorios (autenticación/
     * disponibilidad): conviene reintentar sin marcar el comprobante como fallido definitivo.
     * El resto se considera permanente (error de datos/configuración) para no reintentar para
     * siempre. <strong>A validar/ampliar con la documentación de AFIP</strong> según los códigos
     * reales que devuelva el servicio.
     */
    private static final Set<String> TRANSIENT_ERROR_CODES = Set.of(
            "600",  // token/sign/cuit de autenticación inválidos o vencidos
            "601",  // error interno de aplicación / cantidad de registros
            "602",  // sin resultados / servicio temporalmente sin datos
            "603"); // servicio no disponible momentáneamente

    /** Código de {@code FECompConsultar} cuando el comprobante consultado no existe en ARCA. */
    private static final String ERROR_NO_EXISTE = "602";

    private final HttpClient httpClient;

    public ArcaWsfeGatewayImpl(HttpClient arcaHttpClient) {
        this.httpClient = arcaHttpClient;
    }

    @Override
    public long consultarUltimoComprobante(String wsfeUrl, ArcaCredentials creds,
                                           long cuit, int puntoVenta, int cbteTipo) {
        String body = """
                <soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/" xmlns:ar="%s">
                  <soapenv:Header/>
                  <soapenv:Body>
                    <ar:FECompUltimoAutorizado>
                      %s
                      <ar:PtoVta>%d</ar:PtoVta>
                      <ar:CbteTipo>%d</ar:CbteTipo>
                    </ar:FECompUltimoAutorizado>
                  </soapenv:Body>
                </soapenv:Envelope>""".formatted(NS, auth(creds, cuit), puntoVenta, cbteTipo);

        Document doc = post(wsfeUrl, NS + "FECompUltimoAutorizado", body);
        lanzarSiHayErrores(doc);

        String nro = SoapXml.firstText(doc, "CbteNro");
        if (nro == null) {
            throw new ArcaTransientException("ARCA no devolvió el último número de comprobante");
        }
        return Long.parseLong(nro.trim());
    }

    @Override
    public CaeResult solicitarCae(String wsfeUrl, ArcaCredentials creds, ComprobanteRequest req) {
        String body = """
                <soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/" xmlns:ar="%s">
                  <soapenv:Header/>
                  <soapenv:Body>
                    <ar:FECAESolicitar>
                      %s
                      <ar:FeCAEReq>
                        <ar:FeCabReq>
                          <ar:CantReg>1</ar:CantReg>
                          <ar:PtoVta>%d</ar:PtoVta>
                          <ar:CbteTipo>%d</ar:CbteTipo>
                        </ar:FeCabReq>
                        <ar:FeDetReq>
                          <ar:FECAEDetRequest>
                            <ar:Concepto>%d</ar:Concepto>
                            <ar:DocTipo>%d</ar:DocTipo>
                            <ar:DocNro>%d</ar:DocNro>
                            <ar:CbteDesde>%d</ar:CbteDesde>
                            <ar:CbteHasta>%d</ar:CbteHasta>
                            <ar:CbteFch>%s</ar:CbteFch>
                            <ar:ImpTotal>%s</ar:ImpTotal>
                            <ar:ImpTotConc>0.00</ar:ImpTotConc>
                            <ar:ImpNeto>%s</ar:ImpNeto>
                            <ar:ImpOpEx>0.00</ar:ImpOpEx>
                            <ar:ImpIVA>%s</ar:ImpIVA>
                            <ar:ImpTrib>0.00</ar:ImpTrib>
                            <ar:MonId>PES</ar:MonId>
                            <ar:MonCotiz>1</ar:MonCotiz>
                            <ar:CondicionIVAReceptorId>%d</ar:CondicionIVAReceptorId>%s%s
                          </ar:FECAEDetRequest>
                        </ar:FeDetReq>
                      </ar:FeCAEReq>
                    </ar:FECAESolicitar>
                  </soapenv:Body>
                </soapenv:Envelope>""".formatted(
                NS, auth(creds, req.cuit()), req.puntoVenta(), req.cbteTipo(),
                req.concepto(), req.docTipo(), req.docNro(),
                req.cbteNumero(), req.cbteNumero(), req.cbteFecha().format(CBTE_FMT),
                money(req.impTotal()), money(req.impNeto()), money(req.impIva()),
                req.condicionIvaReceptorId(), cbtesAsocSection(req), ivaSection(req));

        Document doc = post(wsfeUrl, NS + "FECAESolicitar", body);
        lanzarSiHayErrores(doc);

        String resultado = SoapXml.firstText(doc, "Resultado");
        // Con CantReg=1 ARCA responde "A" (aprobado) o "R" (rechazado). Un valor inesperado (p. ej.
        // "P" parcial, propio de envíos en lote) se trata como rechazo, pero se loguea para diagnóstico.
        if (resultado != null && !"A".equalsIgnoreCase(resultado) && !"R".equalsIgnoreCase(resultado)) {
            log.warn("Resultado inesperado de ARCA en FECAESolicitar: '{}' (se trata como rechazo)", resultado);
        }
        boolean aprobado = "A".equalsIgnoreCase(resultado);

        String cae = SoapXml.firstText(doc, "CAE");
        String caeVto = SoapXml.firstText(doc, "CAEFchVto");
        String observaciones = extraerObservaciones(doc);

        if (!aprobado) {
            String detalle = observaciones != null ? observaciones : "ARCA rechazó el comprobante";
            return new CaeResult(false, null, null, req.cbteNumero(), detalle);
        }

        LocalDate vto = (caeVto != null && !caeVto.isBlank())
                ? LocalDate.parse(caeVto.trim(), CBTE_FMT) : null;
        return new CaeResult(true, cae != null ? cae.trim() : null, vto, req.cbteNumero(), observaciones);
    }

    @Override
    public Optional<CaeResult> consultarComprobante(String wsfeUrl, ArcaCredentials creds,
                                                    long cuit, int puntoVenta, int cbteTipo, long cbteNumero) {
        String body = """
                <soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/" xmlns:ar="%s">
                  <soapenv:Header/>
                  <soapenv:Body>
                    <ar:FECompConsultar>
                      %s
                      <ar:FeCompConsReq>
                        <ar:CbteTipo>%d</ar:CbteTipo>
                        <ar:CbteNro>%d</ar:CbteNro>
                        <ar:PtoVta>%d</ar:PtoVta>
                      </ar:FeCompConsReq>
                    </ar:FECompConsultar>
                  </soapenv:Body>
                </soapenv:Envelope>""".formatted(NS, auth(creds, cuit), cbteTipo, cbteNumero, puntoVenta);

        Document doc = post(wsfeUrl, NS + "FECompConsultar", body);

        // Si ARCA informa que el comprobante no existe, el número sigue libre: Optional vacío.
        if (contieneCodigoError(doc, ERROR_NO_EXISTE)) {
            return Optional.empty();
        }
        lanzarSiHayErrores(doc);

        // FECompConsultar devuelve el comprobante en <ResultGet>. Si no vino el número, no existe.
        String nro = SoapXml.firstText(doc, "CbteDesde");
        if (nro == null) {
            nro = SoapXml.firstText(doc, "CbteNro");
        }
        if (nro == null) {
            return Optional.empty();
        }

        String resultado = SoapXml.firstText(doc, "Resultado");
        boolean aprobado = "A".equalsIgnoreCase(resultado);
        String cae = SoapXml.firstText(doc, "CodAutorizacion");
        if (cae == null) {
            cae = SoapXml.firstText(doc, "CAE");
        }
        String caeVto = SoapXml.firstText(doc, "FchVto");
        if (caeVto == null) {
            caeVto = SoapXml.firstText(doc, "CAEFchVto");
        }
        LocalDate vto = (caeVto != null && !caeVto.isBlank())
                ? LocalDate.parse(caeVto.trim(), CBTE_FMT) : null;

        return Optional.of(new CaeResult(
                aprobado, cae != null ? cae.trim() : null, vto, cbteNumero, extraerObservaciones(doc)));
    }

    // -------------------------------------------------------------------------
    // Construcción de fragmentos XML
    // -------------------------------------------------------------------------

    private String auth(ArcaCredentials creds, long cuit) {
        return """
                <ar:Auth>
                  <ar:Token>%s</ar:Token>
                  <ar:Sign>%s</ar:Sign>
                  <ar:Cuit>%d</ar:Cuit>
                </ar:Auth>""".formatted(creds.token(), creds.sign(), cuit);
    }

    /** Sección {@code <CbtesAsoc>} solo en notas de crédito (referencia a la factura original). */
    private String cbtesAsocSection(ComprobanteRequest req) {
        ComprobanteAsociado asoc = req.comprobanteAsociado();
        if (asoc == null) {
            return "";
        }
        return """

                            <ar:CbtesAsoc>
                              <ar:CbteAsoc>
                                <ar:Tipo>%d</ar:Tipo>
                                <ar:PtoVta>%d</ar:PtoVta>
                                <ar:Nro>%d</ar:Nro>
                                <ar:Cuit>%d</ar:Cuit>
                              </ar:CbteAsoc>
                            </ar:CbtesAsoc>""".formatted(
                asoc.tipo(), asoc.puntoVenta(), asoc.numero(), req.cuit());
    }

    /** Sección {@code <Iva>} solo si el comprobante discrimina IVA (Factura B de RI). */
    private String ivaSection(ComprobanteRequest req) {
        if (req.ivaAlicuotaId() == null || req.impIva().signum() == 0) {
            return "";
        }
        return """

                            <ar:Iva>
                              <ar:AlicIva>
                                <ar:Id>%d</ar:Id>
                                <ar:BaseImp>%s</ar:BaseImp>
                                <ar:Importe>%s</ar:Importe>
                              </ar:AlicIva>
                            </ar:Iva>""".formatted(
                req.ivaAlicuotaId(), money(req.impNeto()), money(req.impIva()));
    }

    private String money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    // -------------------------------------------------------------------------
    // HTTP + parseo
    // -------------------------------------------------------------------------

    private Document post(String wsfeUrl, String soapAction, String body) {
        if (wsfeUrl == null || wsfeUrl.isBlank()) {
            throw new ArcaBusinessException("No está configurada la URL del WSFE de ARCA");
        }
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(wsfeUrl))
                    .timeout(Duration.ofSeconds(30))
                    .header("Content-Type", "text/xml; charset=utf-8")
                    .header("SOAPAction", soapAction)
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> response =
                    httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

            Document doc = SoapXml.parse(response.body());
            String fault = SoapXml.firstText(doc, "faultstring");
            if (fault != null && !fault.isBlank()) {
                throw new ArcaTransientException("El WSFE de ARCA devolvió un error SOAP: " + fault.trim());
            }
            if (response.statusCode() != 200) {
                throw new ArcaTransientException("El WSFE de ARCA respondió " + response.statusCode());
            }
            return doc;
        } catch (ArcaTransientException | ArcaBusinessException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ArcaTransientException("La llamada al WSFE de ARCA fue interrumpida");
        } catch (Exception e) {
            throw new ArcaTransientException("No se pudo contactar al WSFE de ARCA: " + e.getMessage(), e);
        }
    }

    /**
     * Lanza si la respuesta trae el bloque {@code <Errors>} a nivel de operación. Distingue:
     * <ul>
     *   <li>códigos en {@link #TRANSIENT_ERROR_CODES} (autenticación/disponibilidad) →
     *       {@link ArcaTransientException}, se reintenta sin consumir el tope;</li>
     *   <li>cualquier otro código (datos/configuración) → {@link ArcaBusinessException} permanente,
     *       para que el comprobante se marque FAILED y no se reintente indefinidamente.</li>
     * </ul>
     * Si conviven códigos transitorios y permanentes, prevalece el permanente (no tiene sentido
     * reintentar algo que ARCA ya rechazó por datos).
     */
    private void lanzarSiHayErrores(Document doc) {
        NodeList errs = doc.getElementsByTagName("Err");
        if (errs.getLength() == 0) {
            return;
        }
        StringBuilder sb = new StringBuilder();
        boolean hayPermanente = false;
        for (int i = 0; i < errs.getLength(); i++) {
            Element err = (Element) errs.item(i);
            String code = textHijo(err, "Code");
            String msg = textHijo(err, "Msg");
            if (!TRANSIENT_ERROR_CODES.contains(code.trim())) {
                hayPermanente = true;
            }
            if (sb.length() > 0) {
                sb.append("; ");
            }
            sb.append("[").append(code).append("] ").append(msg);
        }
        if (hayPermanente) {
            throw new ArcaBusinessException("ARCA rechazó la operación: " + sb);
        }
        throw new ArcaTransientException("ARCA devolvió errores: " + sb);
    }

    /** {@code true} si el bloque {@code <Errors>} contiene el código dado. */
    private boolean contieneCodigoError(Document doc, String codigo) {
        NodeList errs = doc.getElementsByTagName("Err");
        for (int i = 0; i < errs.getLength(); i++) {
            Element err = (Element) errs.item(i);
            if (codigo.equals(textHijo(err, "Code").trim())) {
                return true;
            }
        }
        return false;
    }

    /** Junta las observaciones (no son errores, pero conviene registrarlas). */
    private String extraerObservaciones(Document doc) {
        NodeList obs = doc.getElementsByTagName("Obs");
        if (obs.getLength() == 0) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < obs.getLength(); i++) {
            Element o = (Element) obs.item(i);
            String code = textHijo(o, "Code");
            String msg = textHijo(o, "Msg");
            if (sb.length() > 0) {
                sb.append("; ");
            }
            sb.append("[").append(code).append("] ").append(msg);
        }
        return sb.toString();
    }

    private String textHijo(Element parent, String tag) {
        NodeList nodes = parent.getElementsByTagName(tag);
        return nodes.getLength() > 0 ? nodes.item(0).getTextContent() : "";
    }
}
