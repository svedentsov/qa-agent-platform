package com.svedentsov.qa.orchestration.runtime.workspace.testdata.local;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LocalJ6TestDataPropertiesTest {

    @Test
    void hasNoFallbackForTheEncryptionSecret() {
        assertThatThrownBy(() -> properties(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("encryption-key");
        assertThatThrownBy(() -> properties("change-me"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("J6_LOCAL_ENCRYPTION_KEY_INVALID");
    }

    @Test
    void acceptsAnExplicitExternalSecretAndKeepsOnlyPublicKeyCoordinates() {
        LocalJ6TestDataProperties properties = properties(
                "A9mL2pQ7sT4vW8yZ1bC5dF0hJ3kN6rU9");

        assertThat(properties.encryptionKeyVersion()).isEqualTo(1);
        assertThat(properties.encryptionKeyId()).isEqualTo("j6-local-v1");
        assertThat(properties.maximumRows()).isEqualTo(10_000);
        assertThat(properties.maximumRetention()).isEqualTo(Duration.ofDays(7));
    }

    private LocalJ6TestDataProperties properties(String key) {
        return new LocalJ6TestDataProperties(
                true, key, null, null, null, null, null, null, null);
    }
}
