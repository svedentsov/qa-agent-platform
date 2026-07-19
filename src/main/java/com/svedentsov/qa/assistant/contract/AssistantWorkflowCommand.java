package com.svedentsov.qa.assistant.contract;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Stable command for invoking an assistant workflow without exposing its runtime implementation. */
public record AssistantWorkflowCommand(
        String goal,
        UUID sessionId,
        String traceId,
        Map<String, Object> context,
        UUID executionId
) {
    public AssistantWorkflowCommand {
        if (goal == null || goal.isBlank()) {
            throw new IllegalArgumentException("goal is required");
        }
        goal = goal.trim();
        traceId = traceId == null || traceId.isBlank() ? null : traceId.trim();
        context = immutableMap(context);
    }

    private static Map<String, Object> immutableMap(Map<String, Object> source) {
        if (source == null || source.isEmpty()) {
            return Map.of();
        }
        return Collections.unmodifiableMap(new LinkedHashMap<>(source));
    }
}
