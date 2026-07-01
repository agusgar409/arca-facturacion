package io.github.agusgar409.arcafacturacion.qr;

import io.github.agusgar409.arcafacturacion.config.ArcaProperties;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;

class ArcaQrGeneratorTest {

    private final ArcaQrGenerator generator = new ArcaQrGenerator(new ArcaProperties());

    @Test
    void buildsUrlWithBase64EncodedJson() {
        String url = generator.buildQrUrl(
                LocalDate.of(2026, 6, 20), 20111111112L, 1, 11, 42,
                new BigDecimal("121.00"), 99, 0L, "71234567890123");

        assertThat(url).startsWith("https://www.afip.gob.ar/fe/qr/?p=");

        String base64 = url.substring(url.indexOf("?p=") + 3);
        String json = new String(Base64.getDecoder().decode(base64), StandardCharsets.UTF_8);

        assertThat(json)
                .contains("\"ver\":1")
                .contains("\"fecha\":\"2026-06-20\"")
                .contains("\"cuit\":20111111112")
                .contains("\"ptoVta\":1")
                .contains("\"tipoCmp\":11")
                .contains("\"nroCmp\":42")
                .contains("\"importe\":121.00")
                .contains("\"moneda\":\"PES\"")
                .contains("\"tipoDocRec\":99")
                .contains("\"nroDocRec\":0")
                .contains("\"codAut\":71234567890123");
    }

    @Test
    void importeAlwaysHasTwoDecimals() {
        String url = generator.buildQrUrl(
                LocalDate.of(2026, 1, 1), 20111111112L, 2, 6, 1,
                new BigDecimal("100"), 99, 0L, "123");

        String json = new String(Base64.getDecoder().decode(
                url.substring(url.indexOf("?p=") + 3)), StandardCharsets.UTF_8);
        assertThat(json).contains("\"importe\":100.00");
    }

    @Test
    void rendersQrAsNonEmptyPng() {
        byte[] png = generator.renderPng("https://www.afip.gob.ar/fe/qr/?p=abc123");

        assertThat(png).isNotEmpty();
        // Cabecera de firma de archivo PNG.
        assertThat(png[0]).isEqualTo((byte) 0x89);
        assertThat(png[1]).isEqualTo((byte) 'P');
        assertThat(png[2]).isEqualTo((byte) 'N');
        assertThat(png[3]).isEqualTo((byte) 'G');
    }
}
