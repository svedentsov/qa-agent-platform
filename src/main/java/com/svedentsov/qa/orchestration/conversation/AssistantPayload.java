package com.svedentsov.qa.orchestration.conversation;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Immutable assistant fields shared by ordinary and agent-runtime conversation commits. */
public record AssistantPayload(
        String content,
        String finalPrompt,
        ModelUsage modelUsage,
        List<Map<String, Object>> workflowTrace
) {

    public AssistantPayload {
        if (content == null || content.isBlank()) {
            throw new IllegalArgumentException("assistant content must not be blank");
        }
        modelUsage = Objects.requireNonNullElse(modelUsage, ModelUsage.empty());
        workflowTrace = ConversationContractSupport.immutableTrace(workflowTrace);
    }

    public static AssistantPayload of(String content) {
        return new AssistantPayload(content, null, ModelUsage.empty(), List.of());
    }
}
