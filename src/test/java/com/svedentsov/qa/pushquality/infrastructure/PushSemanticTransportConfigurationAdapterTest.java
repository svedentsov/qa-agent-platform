package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class PushSemanticTransportConfigurationAdapterTest {
    @Test
    void exposesTheSameEffectiveSettingsWithoutEndpointOrCredentials() throws Exception {
        var settings = new PushSemanticProviderConfiguration.PushSemanticProviderSettings(Duration.ofMinutes(4), 8192);
        var actual = new PushSemanticTransportConfigurationAdapter(settings).current();
        assertThat(actual.responseTimeoutMillis()).isEqualTo(settings.responseTimeout().toMillis());
        assertThat(actual.maxResponseBytes()).isEqualTo(settings.maxResponseBytes());
        assertThat(actual.connectTimeoutMillis()).isEqualTo(PushSemanticProviderConfiguration.CONNECT_TIMEOUT_MILLIS);
        assertThat(new ObjectMapper().writeValueAsString(actual)).doesNotContain("http://", "https://", "endpoint", "apiKey", "password");
    }
}
