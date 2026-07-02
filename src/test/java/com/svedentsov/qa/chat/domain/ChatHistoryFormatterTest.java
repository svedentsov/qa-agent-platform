package com.svedentsov.qa.chat.domain;

import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ChatHistoryFormatterTest {

    private final ChatHistoryFormatter formatter = new ChatHistoryFormatter();

    @Test
    void formatEntryUsesRussianRoleLabels() {
        String formatted = formatter.formatEntry(
                "USER",
                "Проверь регрессию платежей",
                OffsetDateTime.parse("2026-07-01T10:15:30+03:00")
        );

        assertThat(formatted)
                .contains("Пользователь:")
                .doesNotContain("USER:");
    }

    @Test
    void formatUsesRussianInternalKnowledgeContextMarker() {
        ChatMessage message = ChatMessage.builder()
                .role(MessageRole.ASSISTANT)
                .content("Ответ по базе знаний")
                .finalPrompt("<doc id=\"kb-1\">контекст</doc>")
                .createdAt(OffsetDateTime.parse("2026-07-01T10:15:30+03:00"))
                .build();

        assertThat(formatter.format(List.of(message)))
                .contains("[Контекст: на основе внутренней базы знаний]")
                .doesNotContain("[Context: Based on internal knowledge base]")
                .doesNotContain("ASSISTANT:");
    }
}
