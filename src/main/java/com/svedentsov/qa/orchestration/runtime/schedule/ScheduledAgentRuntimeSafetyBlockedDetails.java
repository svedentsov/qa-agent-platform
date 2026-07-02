package com.svedentsov.qa.orchestration.runtime.schedule;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Детали события трассы для планового запуска, заблокированного профилем безопасности.
 */
record ScheduledAgentRuntimeSafetyBlockedDetails(
        Long scheduledJobId,
        UUID runtimeRunId,
        String sessionId,
        String targetType,
        String triggerType,
        String failureType,
        Map<String, Object> safetyDetails
) {

    ScheduledAgentRuntimeSafetyBlockedDetails {
        sessionId = safeText(sessionId);
        targetType = safeText(targetType);
        triggerType = safeText(triggerType);
        failureType = safeText(failureType);
        safetyDetails = AgentRuntimeImmutableMaps.copyNestedNullableValues(safetyDetails);
    }

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>(safetyDetails);
        // Safety details are supplemental; blocked-run identity keys below are authoritative.
        details.put("scheduledJobId", scheduledJobId);
        details.put("runtimeRunId", runtimeRunId == null ? null : runtimeRunId.toString());
        details.put("sessionId", sessionId);
        details.put("targetType", targetType);
        details.put("triggerType", triggerType);
        details.put("scheduledSafetyBlocked", true);
        details.put("failureType", failureType);
        details.put("rawPromptIncluded", false);
        return AgentRuntimeRedactor.redactNullableMap(details);
    }

    private static String safeText(String value) {
        return value == null ? null : AgentRuntimeRedactor.redactText(value);
    }
}
