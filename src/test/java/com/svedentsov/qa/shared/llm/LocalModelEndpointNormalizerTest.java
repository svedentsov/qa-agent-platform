package com.svedentsov.qa.shared.llm;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LocalModelEndpointNormalizerTest {

    private final LocalModelEndpointNormalizer normalizer = new LocalModelEndpointNormalizer();

    @Test
    void addsOpenAiCompatibleV1PathForLocalEndpoints() {
        String normalized = normalizer.normalizeOpenAiCompatibleBaseUrl("http://localhost:11434//responses/");

        assertThat(normalized).isEqualTo("http://localhost:11434/v1/");
        assertThat(normalizer.isLocalEndpoint(normalized)).isTrue();
    }

    @Test
    void removesResponsesSuffixFromRemoteOpenAiCompatibleEndpoint() {
        String normalized = normalizer.normalizeOpenAiCompatibleBaseUrl("https://api.openai.com/v1/responses/");

        assertThat(normalized).isEqualTo("https://api.openai.com/v1/");
        assertThat(normalizer.isLocalEndpoint(normalized)).isFalse();
    }

    @Test
    void rejectsMalformedEndpoint() {
        assertThatThrownBy(() -> normalizer.normalizeOpenAiCompatibleBaseUrl("not-a-url"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Некорректный endpoint локальной модели");
    }
}
