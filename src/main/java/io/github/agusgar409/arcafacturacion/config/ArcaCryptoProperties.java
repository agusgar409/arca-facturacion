package io.github.agusgar409.arcafacturacion.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configura la clave de cifrado en reposo (AES-256-GCM) usada por la librería para el certificado,
 * la clave privada y el Ticket de Acceso (TA) de cada tenant.
 *
 * <p>A diferencia del nombre de env var hardcodeado que usa Mesaza internamente
 * ({@code MERCADOPAGO_TOKEN_ENC_KEY}, heredado de su uso compartido con el token de MercadoPago),
 * esta librería no impone ningún nombre de variable de entorno: el host bindea
 * {@code arca.crypto.encryption-key-base64} desde la env var que prefiera, p. ej.:
 * {@code arca.crypto.encryption-key-base64: ${MI_CLAVE_DE_CIFRADO}}.</p>
 */
@ConfigurationProperties(prefix = "arca.crypto")
public class ArcaCryptoProperties {

    /** Clave AES-256 (32 bytes) codificada en Base64 estándar. */
    private String encryptionKeyBase64;

    /**
     * Si {@code true}, permite arrancar sin una clave real (usa una clave de desarrollo fija con
     * solo un warning). Pensado exclusivamente para perfiles de test/desarrollo del host —
     * <strong>nunca activar en producción</strong>.
     */
    private boolean allowInsecureDevKey = false;

    public String getEncryptionKeyBase64() { return encryptionKeyBase64; }
    public void setEncryptionKeyBase64(String encryptionKeyBase64) { this.encryptionKeyBase64 = encryptionKeyBase64; }

    public boolean isAllowInsecureDevKey() { return allowInsecureDevKey; }
    public void setAllowInsecureDevKey(boolean allowInsecureDevKey) { this.allowInsecureDevKey = allowInsecureDevKey; }
}
