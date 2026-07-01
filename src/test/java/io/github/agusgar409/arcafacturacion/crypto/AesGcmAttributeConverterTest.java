package io.github.agusgar409.arcafacturacion.crypto;

import io.github.agusgar409.arcafacturacion.config.ArcaCryptoProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests del conversor AES-256-GCM. Usa {@code allowInsecureDevKey=true} sin clave configurada,
 * lo que aplica la dev key fija (32 bytes) y hace el cifrado/descifrado determinístico para el test.
 */
class AesGcmAttributeConverterTest {

    private AesGcmAttributeConverter converter;

    @BeforeEach
    void setUp() {
        ArcaCryptoProperties properties = new ArcaCryptoProperties();
        properties.setAllowInsecureDevKey(true);
        converter = new AesGcmAttributeConverter(properties);
    }

    @Test
    void encryptThenDecrypt_roundTrips() {
        String plain = "TEST-certificado-pem-o-token-123";

        String encrypted = converter.convertToDatabaseColumn(plain);
        String decrypted = converter.convertToEntityAttribute(encrypted);

        assertThat(decrypted).isEqualTo(plain);
    }

    @Test
    void convertToDatabaseColumn_returnsNullForNull() {
        assertThat(converter.convertToDatabaseColumn(null)).isNull();
    }

    @Test
    void convertToEntityAttribute_returnsNullForNull() {
        assertThat(converter.convertToEntityAttribute(null)).isNull();
    }

    @Test
    void encryption_isNonDeterministic_dueToRandomIv() {
        String plain = "mismo-texto";

        String a = converter.convertToDatabaseColumn(plain);
        String b = converter.convertToDatabaseColumn(plain);

        // IV aleatorio por cifrado → dos textos cifrados distintos...
        assertThat(a).isNotEqualTo(b);
        // ...pero ambos descifran al mismo texto plano.
        assertThat(converter.convertToEntityAttribute(a)).isEqualTo(plain);
        assertThat(converter.convertToEntityAttribute(b)).isEqualTo(plain);
    }

    @Test
    void encryptedValue_isBase64AndNotPlaintext() {
        String plain = "secreto";
        String encrypted = converter.convertToDatabaseColumn(plain);

        assertThat(encrypted).isNotEqualTo(plain);
        assertThat(Base64.getDecoder().decode(encrypted)).isNotEmpty();
    }

    @Test
    void convertToEntityAttribute_throwsOnInvalidValue() {
        assertThatThrownBy(() -> converter.convertToEntityAttribute("AAAA"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void convertToEntityAttribute_throwsOnTamperedCiphertext() {
        String encrypted = converter.convertToDatabaseColumn("dato");
        char last = encrypted.charAt(encrypted.length() - 1);
        String tampered = encrypted.substring(0, encrypted.length() - 1) + (last == 'A' ? 'B' : 'A');

        assertThatThrownBy(() -> converter.convertToEntityAttribute(tampered))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void constructor_throwsWhenKeyMissingAndDevKeyNotAllowed() {
        ArcaCryptoProperties strict = new ArcaCryptoProperties();
        strict.setAllowInsecureDevKey(false);

        assertThatThrownBy(() -> new AesGcmAttributeConverter(strict))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("arca.crypto.encryption-key-base64");
    }

    @Test
    void constructor_throwsWhenKeyHasWrongLength() {
        ArcaCryptoProperties badLength = new ArcaCryptoProperties();
        badLength.setEncryptionKeyBase64(Base64.getEncoder().encodeToString(new byte[16]));

        assertThatThrownBy(() -> new AesGcmAttributeConverter(badLength))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("32 bytes");
    }
}
