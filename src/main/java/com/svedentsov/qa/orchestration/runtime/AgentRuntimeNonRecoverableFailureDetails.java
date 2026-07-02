package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Details события невосстанавливаемого runtime-сбоя, из которого строится failed-turn fixture.
 */
record AgentRuntimeNonRecoverableFailureDetails(
        String marker,
        String taskId,
        String sessionId,
        String fixtureType,
        String errorType,
        boolean recoverable,
        boolean failureFixture,
        boolean payloadRedacted,
        boolean rawPayloadIncluded
) {

    static AgentRuntimeNonRecoverableFailureDetails decision(String marker) {
        return new AgentRuntimeNonRecoverableFailureDetails(
                safeMarker(marker),
                "",
                "",
                "failed-turn",
                "",
                false,
                true,
                true,
                false
        );
    }

    static AgentRuntimeNonRecoverableFailureDetails failed(UUID taskId, UUID sessionId, String marker) {
        return new AgentRuntimeNonRecoverableFailureDetails(
                safeMarker(marker),
                stringValue(taskId),
                stringValue(sessionId),
                "failed-turn",
                AgentRuntimeFailedException.class.getSimpleName(),
                false,
                true,
                true,
                false
        );
    }

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("marker", marker);
        if (hasText(taskId)) {
            details.put("taskId", taskId);
        }
        if (hasText(sessionId)) {
            details.put("sessionId", sessionId);
        }
        details.put("fixtureType", fixtureType);
        if (hasText(errorType)) {
            details.put("errorType", errorType);
        }
        details.put("recoverable", recoverable);
        details.put("failureFixture", failureFixture);
        details.put("payloadRedacted", payloadRedacted);
        details.put("rawPayloadIncluded", rawPayloadIncluded);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    private static String safeMarker(String marker) {
        return hasText(marker) ? AgentRuntimeRedactor.redactText(marker.trim()) : "NON_RECOVERABLE_FAILURE";
    }

    private static String stringValue(UUID value) {
        return value == null ? "" : value.toString();
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
