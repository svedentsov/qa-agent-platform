package com.svedentsov.qa.assistant.contract;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Full framework-neutral request used by external assistant entry points. */
public record AssistantTurnRequest(
        String query,
        UUID sessionId,
        UUID parentMessageId,
        String context,
        List<AssistantMessage> history,
        AssistantRagOptions ragOptions,
        AssistantOpenApiSource openApiSource,
        List<UUID> fileIds,
        List<UUID> knowledgePageIds,
        List<AssistantPromptUsage> promptUsages,
        List<AssistantAgentInvocation> agentMentions,
        String modelName,
        AssistantInteractionMode mode,
        UUID clientTurnId
) {
    public AssistantTurnRequest {
        clientTurnId = Objects.requireNonNull(clientTurnId, "clientTurnId is required");
        if (clientTurnId.getMostSignificantBits() == 0L && clientTurnId.getLeastSignificantBits() == 0L) {
            throw new IllegalArgumentException("clientTurnId must not be the nil UUID");
        }
        history = immutableNullableList(history);
        fileIds = immutableNullableList(fileIds);
        knowledgePageIds = immutableNullableList(knowledgePageIds);
        promptUsages = immutableNullableList(promptUsages);
        agentMentions = immutableNullableList(agentMentions);
    }

    private static <T> List<T> immutableNullableList(List<T> values) {
        return values == null ? null : Collections.unmodifiableList(new ArrayList<>(values));
    }
}
