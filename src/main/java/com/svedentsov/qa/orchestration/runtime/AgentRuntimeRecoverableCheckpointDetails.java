package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Детали трассы для тестового восстанавливаемого сбоя агентской среды.
 */
record AgentRuntimeRecoverableCheckpointDetails(
        String type,
        UUID taskId,
        UUID sessionId,
        String checkpointId,
        boolean recoverable,
        String marker,
        String resumeAnswer,
        Boolean payloadRedacted
) {

    AgentRuntimeRecoverableCheckpointDetails {
        type = redactNullableText(type);
        checkpointId = redactNullableText(checkpointId);
        marker = redactNullableText(marker);
        resumeAnswer = redactNullableText(resumeAnswer);
    }

    static AgentRuntimeRecoverableCheckpointDetails decision(String marker) {
        return new AgentRuntimeRecoverableCheckpointDetails(
                "RECOVERABLE_CHECKPOINT_TEST",
                null,
                null,
                null,
                true,
                marker,
                null,
                null
        );
    }

    static AgentRuntimeRecoverableCheckpointDetails checkpoint(UUID taskId, UUID sessionId, String marker) {
        return new AgentRuntimeRecoverableCheckpointDetails(
                null,
                taskId,
                sessionId,
                "checkpoint:" + (taskId == null ? "unknown" : taskId),
                true,
                marker,
                marker + "_RESUMED_FROM_CHECKPOINT",
                true
        );
    }

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        putIfPresent(details, "type", type);
        putIfPresent(details, "taskId", taskId == null ? null : taskId.toString());
        putIfPresent(details, "sessionId", sessionId == null ? null : sessionId.toString());
        putIfPresent(details, "checkpointId", checkpointId);
        details.put("recoverable", recoverable);
        putIfPresent(details, "marker", marker);
        putIfPresent(details, "resumeAnswer", resumeAnswer);
        putIfPresent(details, "payloadRedacted", payloadRedacted);
        if (taskId == null && checkpointId != null) {
            details.put("taskId", "");
        }
        if (sessionId == null && checkpointId != null) {
            details.put("sessionId", "");
        }
        return AgentRuntimeImmutableMaps.copyNullableValues(details);
    }

    private static void putIfPresent(Map<String, Object> details, String key, Object value) {
        if (value != null) {
            details.put(key, value);
        }
    }

    private static String redactNullableText(String value) {
        return value == null ? null : AgentRuntimeRedactor.redactText(value);
    }
}
