package com.svedentsov.qa.shared.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsConfigurationSource;
import org.springframework.web.reactive.config.CorsRegistry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class WebFluxConfigTest {

    @Test
    void emptyProductionAllowlistRemainsSameOriginOnlyWithoutCredentialedWildcard() {
        WebFluxConfig config = new WebFluxConfig("");
        CorsRegistry registry = mock(CorsRegistry.class);

        config.addCorsMappings(registry);

        verifyNoInteractions(registry);

        CorsConfigurationSource source = config.corsConfigurationSource();
        CorsConfiguration cors = source.getCorsConfiguration(MockServerWebExchange.from(
                MockServerHttpRequest.get("https://qa.example.test/api/v1/auth/me").build()
        ));

        assertThat(cors).isNotNull();
        assertThat(cors.getAllowedOrigins()).isNullOrEmpty();
        assertThat(cors.getAllowedOriginPatterns()).isEmpty();
        assertThat(cors.getAllowCredentials()).isTrue();
        assertThatCode(cors::validateAllowCredentials).doesNotThrowAnyException();
    }
}
