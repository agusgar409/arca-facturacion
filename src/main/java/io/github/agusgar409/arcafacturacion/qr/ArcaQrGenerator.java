package io.github.agusgar409.arcafacturacion.qr;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.qrcode.QRCodeWriter;
import io.github.agusgar409.arcafacturacion.config.ArcaProperties;
import io.github.agusgar409.arcafacturacion.exception.ArcaBusinessException;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.Map;

/**
 * Construye la URL del código QR obligatorio en los comprobantes (RG 4892).
 *
 * <p>El QR codifica un JSON con los datos del comprobante, en Base64, como parámetro {@code p}
 * de la URL pública de ARCA. La imagen del QR se renderiza a partir de esta URL.</p>
 */
@Component
public class ArcaQrGenerator {

    private static final DateTimeFormatter FECHA_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private final ArcaProperties properties;

    public ArcaQrGenerator(ArcaProperties properties) {
        this.properties = properties;
    }

    /**
     * Construye la URL del QR para un comprobante autorizado.
     *
     * @param fecha       fecha del comprobante
     * @param cuit        CUIT del emisor
     * @param puntoVenta  punto de venta
     * @param cbteTipo    tipo de comprobante (código ARCA)
     * @param cbteNumero  número de comprobante
     * @param importe     importe total
     * @param docTipo     tipo de documento del receptor
     * @param docNro      número de documento del receptor
     * @param cae         código de autorización (CAE)
     * @return URL pública del QR (con el JSON codificado en Base64)
     */
    public String buildQrUrl(LocalDate fecha, long cuit, int puntoVenta, int cbteTipo,
                             long cbteNumero, BigDecimal importe, int docTipo, long docNro, String cae) {
        String json = ("{"
                + "\"ver\":1,"
                + "\"fecha\":\"%s\","
                + "\"cuit\":%d,"
                + "\"ptoVta\":%d,"
                + "\"tipoCmp\":%d,"
                + "\"nroCmp\":%d,"
                + "\"importe\":%s,"
                + "\"moneda\":\"PES\","
                + "\"ctz\":1,"
                + "\"tipoDocRec\":%d,"
                + "\"nroDocRec\":%d,"
                + "\"tipoCodAut\":\"E\","
                + "\"codAut\":%s"
                + "}").formatted(
                fecha.format(FECHA_FMT), cuit, puntoVenta, cbteTipo, cbteNumero,
                importe.setScale(2, RoundingMode.HALF_UP).toPlainString(),
                docTipo, docNro, cae);

        String encoded = Base64.getEncoder()
                .encodeToString(json.getBytes(StandardCharsets.UTF_8));
        return properties.getQrBaseUrl() + encoded;
    }

    /**
     * Renderiza una URL de QR como imagen PNG (300x300) para mostrar/imprimir en el comprobante.
     *
     * @param qrUrl URL a codificar (ver {@link #buildQrUrl})
     * @return bytes del PNG
     */
    public byte[] renderPng(String qrUrl) {
        try {
            var matrix = new QRCodeWriter().encode(
                    qrUrl, BarcodeFormat.QR_CODE, 300, 300, Map.of(EncodeHintType.MARGIN, 2));
            var out = new ByteArrayOutputStream();
            MatrixToImageWriter.writeToStream(matrix, "PNG", out);
            return out.toByteArray();
        } catch (WriterException | IOException e) {
            throw new ArcaBusinessException("No se pudo generar la imagen del QR");
        }
    }
}
