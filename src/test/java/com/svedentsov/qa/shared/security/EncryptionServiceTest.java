package com.svedentsov.qa.shared.security;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.security.SecureRandom;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EncryptionServiceTest {

    private static final byte[] KEY = Base64.getDecoder().decode(
            "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY="
    );

    @Test
    void usesRandomNonceAndAuthenticatesEnvelope() {
        EncryptionService service = new EncryptionService(KEY, "test-key", new SecureRandom());

        String first = service.encrypt("same-secret");
        String second = service.encrypt("same-secret");

        assertThat(first).startsWith("v1.test-key.");
        assertThat(second).startsWith("v1.test-key.");
        assertThat(first).isNotEqualTo(second);
        assertThat(service.decrypt(first)).isEqualTo("same-secret");
        assertThat(service.decrypt(second)).isEqualTo("same-secret");
    }

    @Test
    void rejectsTamperedEnvelope() {
        EncryptionService service = new EncryptionService(KEY, "test-key", new SecureRandom());
        String envelope = service.encrypt("protected-secret");
        String[] parts = envelope.split("\\.");
        byte[] ciphertextAndTag = Base64.getUrlDecoder().decode(parts[3]);
        ciphertextAndTag[0] ^= 0x01;
        parts[3] = Base64.getUrlEncoder().withoutPadding().encodeToString(ciphertextAndTag);
        String tampered = String.join(".", parts);

        assertThatThrownBy(() -> service.decrypt(tampered))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageNotContaining("protected-secret")
                .hasMessageContaining("authentication");
    }

    @Test
    void refusesLegacyCiphertext() {
        EncryptionService service = new EncryptionService(KEY, "test-key", new SecureRandom());

        assertThatThrownBy(() -> service.decrypt("mC0fXcEnZpXclegacy"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("decryption")
                .hasMessageNotContaining("mC0fXcEnZpXclegacy");
    }

    @Test
    void productionRefusesMissingKeyFile() {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("production");

        assertThatThrownBy(() -> new EncryptionService(environment, ""))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("key file")
                .hasMessageNotContaining("DefaultSecretKey");
    }
}
