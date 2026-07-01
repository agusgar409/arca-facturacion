package io.github.agusgar409.arcafacturacion.crypto;

import io.github.agusgar409.arcafacturacion.config.ArcaCryptoProperties;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ArcaCryptoKeyStartupValidatorTest {

    private void validate(ArcaCryptoProperties properties) throws Exception {
        ArcaCryptoKeyStartupValidator validator = new ArcaCryptoKeyStartupValidator(properties);
        Method validate = ArcaCryptoKeyStartupValidator.class.getDeclaredMethod("validate");
        validate.setAccessible(true);
        try {
            validate.invoke(validator);
        } catch (java.lang.reflect.InvocationTargetException e) {
            if (e.getCause() instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw e;
        }
    }

    @Test
    void abortsWhenKeyMissingAndDevKeyNotAllowed() {
        ArcaCryptoProperties properties = new ArcaCryptoProperties();

        assertThatThrownBy(() -> validate(properties))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("allow-insecure-dev-key");
    }

    @Test
    void doesNotAbortWhenDevKeyExplicitlyAllowed() {
        ArcaCryptoProperties properties = new ArcaCryptoProperties();
        properties.setAllowInsecureDevKey(true);

        assertThatCode(() -> validate(properties)).doesNotThrowAnyException();
    }

    @Test
    void doesNotAbortWithARealKeyEvenWithoutTheFlag() {
        ArcaCryptoProperties properties = new ArcaCryptoProperties();
        properties.setEncryptionKeyBase64(Base64.getEncoder().encodeToString("12345678901234567890123456789012".getBytes()));

        assertThatCode(() -> validate(properties)).doesNotThrowAnyException();
    }

    @Test
    void abortsWhenKeyIsAllZeroesEvenIfConfigured() {
        ArcaCryptoProperties properties = new ArcaCryptoProperties();
        properties.setEncryptionKeyBase64(Base64.getEncoder().encodeToString(new byte[32]));

        assertThatThrownBy(() -> validate(properties)).isInstanceOf(IllegalStateException.class);
    }
}
