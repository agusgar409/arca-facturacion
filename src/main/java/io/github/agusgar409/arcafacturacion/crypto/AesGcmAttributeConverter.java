package io.github.agusgar409.arcafacturacion.crypto;

import io.github.agusgar409.arcafacturacion.config.ArcaCryptoProperties;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Conversor JPA que cifra/descifra {@code String} con AES-256-GCM en reposo.
 *
 * <p>Esquema de codificación: {@code Base64(IV || ciphertext+tag)}. El IV (12 bytes aleatorios) se
 * prefija al texto cifrado para que cada cifrado produzca un valor diferente aun con el mismo texto
 * plano.</p>
 *
 * <p>La clave sale de {@link ArcaCryptoProperties#getEncryptionKeyBase64()} (32 bytes en Base64,
 * AES-256). Registrado como {@code @Component} para que Spring lo inyecte vía el
 * {@code SpringBeanContainer} de Hibernate (Spring Boot habilita esto automáticamente para
 * convertidores JPA anotados con {@code @Component}).</p>
 *
 * <p><strong>ADVERTENCIA:</strong> si la clave cambia en producción, todos los valores cifrados
 * guardados (certificados, claves privadas, Tickets de Acceso) se vuelven ilegibles.</p>
 */
@Component
@Converter(autoApply = false)
public class AesGcmAttributeConverter implements AttributeConverter<String, String> {

    private static final Logger log = LoggerFactory.getLogger(AesGcmAttributeConverter.class);

    private static final String ALGORITHM = "AES/GCM/NoPadding";
    private static final int IV_LENGTH_BYTES = 12;
    private static final int TAG_LENGTH_BITS = 128;

    /**
     * Clave de desarrollo fija (usada SOLO cuando {@code arca.crypto.allow-insecure-dev-key=true}
     * y no hay clave real configurada). {@link ArcaCryptoKeyStartupValidator} aborta el arranque en
     * cualquier otro caso.
     */
    static final String DEV_KEY_BASE64 = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="; // 32 bytes de ceros

    private final SecretKey secretKey;

    public AesGcmAttributeConverter(ArcaCryptoProperties properties) {
        String key = properties.getEncryptionKeyBase64();
        if (key == null || key.isBlank()) {
            if (!properties.isAllowInsecureDevKey()) {
                throw new IllegalStateException(
                        "arca.crypto.encryption-key-base64 no está configurada. Definí una clave "
                        + "aleatoria de 32 bytes en Base64 (openssl rand -base64 32), o activá "
                        + "arca.crypto.allow-insecure-dev-key=true solo en perfiles de test/desarrollo.");
            }
            log.warn("[arca-facturacion] arca.crypto.encryption-key-base64 no configurada. "
                     + "Usando una clave de desarrollo fija — NO apto para producción.");
            key = DEV_KEY_BASE64;
        }
        byte[] keyBytes = Base64.getDecoder().decode(key);
        if (keyBytes.length != 32) {
            throw new IllegalStateException(
                "arca.crypto.encryption-key-base64 debe ser exactamente 32 bytes en Base64 (AES-256). "
                + "Largo actual: " + keyBytes.length + " bytes.");
        }
        this.secretKey = new SecretKeySpec(keyBytes, "AES");
    }

    /**
     * Cifra el atributo antes de persistirlo.
     * @param atributo valor en texto plano; si es {@code null} se devuelve {@code null}.
     */
    @Override
    public String convertToDatabaseColumn(String atributo) {
        if (atributo == null) {
            return null;
        }
        try {
            byte[] iv = new byte[IV_LENGTH_BYTES];
            new SecureRandom().nextBytes(iv);

            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.ENCRYPT_MODE, secretKey, new GCMParameterSpec(TAG_LENGTH_BITS, iv));
            byte[] ciphertext = cipher.doFinal(atributo.getBytes(java.nio.charset.StandardCharsets.UTF_8));

            // Formato: IV (12 bytes) || ciphertext+tag → Base64
            byte[] combinado = new byte[iv.length + ciphertext.length];
            System.arraycopy(iv, 0, combinado, 0, iv.length);
            System.arraycopy(ciphertext, 0, combinado, iv.length, ciphertext.length);

            return Base64.getEncoder().encodeToString(combinado);
        } catch (Exception e) {
            throw new IllegalStateException("Error al cifrar el atributo JPA", e);
        }
    }

    /**
     * Descifra el valor almacenado en la base de datos.
     * @param valorBd valor cifrado en Base64; si es {@code null} se devuelve {@code null}.
     */
    @Override
    public String convertToEntityAttribute(String valorBd) {
        if (valorBd == null) {
            return null;
        }
        try {
            byte[] combinado = Base64.getDecoder().decode(valorBd);

            byte[] iv = new byte[IV_LENGTH_BYTES];
            byte[] ciphertext = new byte[combinado.length - IV_LENGTH_BYTES];
            System.arraycopy(combinado, 0, iv, 0, IV_LENGTH_BYTES);
            System.arraycopy(combinado, IV_LENGTH_BYTES, ciphertext, 0, ciphertext.length);

            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.DECRYPT_MODE, secretKey, new GCMParameterSpec(TAG_LENGTH_BITS, iv));
            byte[] plaintext = cipher.doFinal(ciphertext);

            return new String(plaintext, java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("Error al descifrar el atributo JPA", e);
        }
    }
}
