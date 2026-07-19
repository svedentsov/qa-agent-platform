package com.svedentsov.qa.assistant.contract;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Framework-neutral command accepted by the assistant application boundary. */
public record AssistantTurnCommand(
        UUID commandId,
        UUID sessionId,
        UUID parentTurnId,
        String text,
        String context,
        String model,
        String interactionMode,
        List<UUID> attachmentIds,
        List<UUID> knowledgeSourceIds,
        Map<String, String> attributes
) implements com.svedentsov.qa.assistant.contract.generated.AssistantTurnCommandContract {
    public AssistantTurnCommand {
        if (commandId == null) {
            throw new IllegalArgumentException("commandId is required");
        }
        text = requireText(text, "text");
        context = normalize(context);
        model = normalize(model);
        interactionMode = normalize(interactionMode);
        attachmentIds = attachmentIds == null ? List.of() : List.copyOf(attachmentIds);
        knowledgeSourceIds = knowledgeSourceIds == null ? List.of() : List.copyOf(knowledgeSourceIds);
        attributes = attributes == null ? Map.of() : Map.copyOf(attributes);
    }

    private static String requireText(String value, String field) {
        String normalized = normalize(value);
        if (normalized == null) {
            throw new IllegalArgumentException(field + " is required");
        }
        return normalized;
    }

    private static String normalize(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
