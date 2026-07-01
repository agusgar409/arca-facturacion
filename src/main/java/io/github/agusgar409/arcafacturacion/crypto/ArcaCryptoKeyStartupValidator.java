package io.github.agusgar409.arcafacturacion.crypto;

import io.github.agusgar409.arcafacturacion.config.ArcaCryptoProperties;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Base64;

/**
 * Aborta el arranque si {@code arca.crypto.encryption-key-base64} falta o es la clave de
 * desarrollo (32 bytes de ceros), salvo que el host active explícitamente
 * {@code arca.crypto.allow-insecure-dev-key=true}.
 *
 * <p>Esa clave cifra material altamente sensible de todos los tenants (certificado y clave
 * privada de ARCA, token/sign del Ticket de Acceso). Arrancar sin una clave real significaría
 * cifrar todo con un valor públicamente conocido: cualquiera con acceso de lectura a la base
 * (backup, réplica, dump) podría descifrarlo. Por eso se falla rápido en vez de continuar con
 * un simple warning.</p>
 *
 * <p>A diferencia del validador equivalente en Mesaza (que infiere "entorno de desarrollo" del
 * nombre del perfil Spring activo — {@code local}/{@code test}), esta librería no asume ninguna
 * convención de nombres de perfil de un consumidor externo: el opt-in es explícito vía
 * {@code arca.crypto.allow-insecure-dev-key}.</p>
 */
@Component
public class ArcaCryptoKeyStartupValidator {

    private static final Logger log = LoggerFactory.getLogger(ArcaCryptoKeyStartupValidator.class);

    private final ArcaCryptoProperties properties;

    public ArcaCryptoKeyStartupValidator(ArcaCryptoProperties properties) {
        this.properties = properties;
    }

    @PostConstruct
    void validate() {
        if (!usandoClaveInsegura()) {
            return;
        }
        if (!properties.isAllowInsecureDevKey()) {
            throw new IllegalStateException(
                    "arca.crypto.encryption-key-base64 no está configurada (o usa la clave de "
                    + "desarrollo). Se aborta el arranque: el material fiscal de los tenants quedaría "
                    + "cifrado con una clave pública conocida. Definí una clave aleatoria de 32 bytes en "
                    + "Base64 (openssl rand -base64 32), o activá arca.crypto.allow-insecure-dev-key=true "
                    + "solo en perfiles de test/desarrollo.");
        }
        log.warn("[arca-facturacion] Usando la clave de cifrado de DESARROLLO "
                 + "(arca.crypto.allow-insecure-dev-key=true). NO apto para producción.");
    }

    /** {@code true} si la clave configurada falta, es la de desarrollo o decodifica a 32 bytes en cero. */
    private boolean usandoClaveInsegura() {
        String key = properties.getEncryptionKeyBase64();
        if (key == null || key.isBlank()) {
            return true;
        }
        if (key.trim().equals(AesGcmAttributeConverter.DEV_KEY_BASE64)) {
            return true;
        }
        try {
            byte[] bytes = Base64.getDecoder().decode(key.trim());
            for (byte b : bytes) {
                if (b != 0) {
                    return false;
                }
            }
            return true; // todos ceros
        } catch (IllegalArgumentException e) {
            // No es Base64 válido: el converter fallará al construir; no es la clave de desarrollo.
            return false;
        }
    }
}
