package com.svedentsov.qa.chat.api.dto;

import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ChatMessageDtoTest {

    @Test
    void includesFastRouteModelAndDurationWithoutTokenMetrics() {
        ChatMessage message = ChatMessage.builder()
                .id(UUID.randomUUID())
                .sessionId(UUID.randomUUID())
                .role(MessageRole.ASSISTANT)
                .content("Exact token: RETRY-070.")
                .createdAt(OffsetDateTime.now())
                .modelName("fast-indexed-extractive")
                .totalTokens(0)
                .durationMs(8L)
                .build();

        ChatMessageDto dto = ChatMessageDto.fromEntity(message);

        assertThat(dto.generationStats()).isNotNull();
        assertThat(dto.generationStats().model()).isEqualTo("fast-indexed-extractive");
        assertThat(dto.generationStats().durationMs()).isEqualTo(8L);
        assertThat(dto.generationStats().totalTokens()).isNull();
        assertThat(dto.generationStats().tokensPerSecond()).isNull();
        assertThat(dto.generationStats().tokenMetricsApplicable()).isFalse();
    }

    @Test
    void omitsZeroDurationAndZeroTokenMetrics() {
        ChatMessage message = ChatMessage.builder()
                .id(UUID.randomUUID())
                .sessionId(UUID.randomUUID())
                .role(MessageRole.ASSISTANT)
                .content("Fast answer without measured duration.")
                .createdAt(OffsetDateTime.now())
                .modelName("fast-indexed-extractive")
                .totalTokens(0)
                .durationMs(0L)
                .build();

        ChatMessageDto dto = ChatMessageDto.fromEntity(message);

        assertThat(dto.generationStats()).isNotNull();
        assertThat(dto.generationStats().model()).isEqualTo("fast-indexed-extractive");
        assertThat(dto.generationStats().totalTokens()).isNull();
        assertThat(dto.generationStats().durationMs()).isNull();
        assertThat(dto.generationStats().tokensPerSecond()).isNull();
        assertThat(dto.generationStats().tokenMetricsApplicable()).isFalse();
    }

    @Test
    void keepsTokenSpeedWhenTokenMetricsAreAvailable() {
        ChatMessage message = ChatMessage.builder()
                .id(UUID.randomUUID())
                .sessionId(UUID.randomUUID())
                .role(MessageRole.ASSISTANT)
                .content("Generated answer.")
                .createdAt(OffsetDateTime.now())
                .modelName("llama3.2")
                .totalTokens(128)
                .durationMs(2000L)
                .build();

        ChatMessageDto dto = ChatMessageDto.fromEntity(message);

        assertThat(dto.generationStats()).isNotNull();
        assertThat(dto.generationStats().model()).isEqualTo("llama3.2");
        assertThat(dto.generationStats().totalTokens()).isEqualTo(128);
        assertThat(dto.generationStats().durationMs()).isEqualTo(2000L);
        assertThat(dto.generationStats().tokensPerSecond()).isEqualTo(64.0);
        assertThat(dto.generationStats().tokenMetricsApplicable()).isTrue();
    }
}
