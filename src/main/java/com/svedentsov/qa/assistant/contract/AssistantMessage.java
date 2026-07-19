package com.svedentsov.qa.assistant.contract;

import java.util.Locale;

/** One framework-neutral message from assistant conversation history. */
public record AssistantMessage(String type, String content) {
    public AssistantMessage {
        if (type == null || type.isBlank()) {
            throw new IllegalArgumentException("type is required");
        }
        String normalized = type.trim().toUpperCase(Locale.ROOT);
        type = switch (normalized) {
            case "USER" -> "user";
            case "ASSISTANT" -> "assistant";
            case "SYSTEM" -> "system";
            case "TOOL" -> "tool";
            default -> throw new IllegalArgumentException("Unsupported message type: " + type);
        };
    }
}
