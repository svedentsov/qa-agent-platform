package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.dto.MessageDto;

/**
 * Короткое видимое планировщику представление одного сообщения истории.
 *
 * <p>Содержит только роль, обрезанный текст и признак обрезки. Полное сообщение
 * остается за пределами снимков памяти и сжатия агентской среды.</p>
 */
public record AgentRuntimeMessageSummary(
        String type,
        String content,
        boolean truncated
) {

    public AgentRuntimeMessageSummary {
        type = type == null ? "" : type.trim();
        content = content == null ? "" : content.trim();
    }

    static AgentRuntimeMessageSummary from(MessageDto message, int maxChars) {
        return from(message, maxChars, "");
    }

    static AgentRuntimeMessageSummary from(MessageDto message, int maxChars, String fallbackType) {
        String originalContent = message == null || message.content() == null ? "" : message.content().trim();
        return new AgentRuntimeMessageSummary(
                safeType(message, fallbackType),
                truncate(originalContent, maxChars),
                originalContent.length() > maxChars
        );
    }

    String summaryLine() {
        return type + ": " + content;
    }

    private static String safeType(MessageDto message, String fallbackType) {
        if (message == null || message.type() == null || message.type().isBlank()) {
            return fallbackType == null ? "" : fallbackType;
        }
        return message.type().trim();
    }

    private static String truncate(String value, int maxChars) {
        if (value == null || value.length() <= maxChars) {
            return value == null ? "" : value;
        }
        return value.substring(0, Math.max(0, maxChars - 1)).trim() + "...";
    }
}
