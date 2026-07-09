package com.svedentsov.qa.orchestration.runtime.schedule;

import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeTraceEvent;
import com.svedentsov.qa.schedule.entity.ScheduledJob;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Типизированная полезная нагрузка для планового запуска, заблокированного профилем безопасности.
 */
record ScheduledAgentRuntimeSafetyBlockedPayload(
        Long scheduledJobId,
        UUID runtimeRunId,
        String sessionId,
        String targetType,
        String triggerType,
        String failureType,
        Map<String, Object> safetyDetails,
        Map<String, Object> reliabilityMetadata
) {

    private static final String MESSAGE = "Плановая задача агентского режима заблокирована профилем безопасности.";

    ScheduledAgentRuntimeSafetyBlockedPayload {
        sessionId = safeText(sessionId);
        targetType = safeText(targetType);
        triggerType = safeText(triggerType);
        failureType = safeText(failureType);
        safetyDetails = AgentRuntimeRedactor.redactNullableMap(AgentRuntimeImmutableMaps.copyNestedNullableValues(safetyDetails));
        reliabilityMetadata = AgentRuntimeRedactor.redactNullableMap(AgentRuntimeImmutableMaps.copyNestedNullableValues(reliabilityMetadata));
    }

    static ScheduledAgentRuntimeSafetyBlockedPayload from(
            ScheduledJob job,
            UUID runId,
            UniversalRequest request,
            ScheduledAgentSafetyProfile.SafetyDecision decision,
            Map<String, Object> reliabilityMetadata
    ) {
        return new ScheduledAgentRuntimeSafetyBlockedPayload(
                job == null ? null : job.getId(),
                runId,
                request == null || request.sessionId() == null ? null : request.sessionId().toString(),
                job == null || job.getTargetType() == null ? null : job.getTargetType().name(),
                job == null || job.getTriggerType() == null ? null : job.getTriggerType().name(),
                decision == null ? null : decision.failureType(),
                decision == null ? Map.of() : decision.details(),
                reliabilityMetadata
        );
    }

    List<Map<String, Object>> trace() {
        return List.of(new ScheduledAgentRuntimeTraceEventPayload(
                AgentRuntimeTraceEvent.SCHEDULED_AGENT_RUNTIME_INCOMPLETE,
                MESSAGE,
                details()
        ).toMap());
    }

    Map<String, Object> toMap() {
        Map<String, Object> data = new LinkedHashMap<>(reliabilityMetadata);
        // Метаданные надежности являются дополнительными; нижележащие ключи идентификации заблокированного запуска являются основными.
        data.put("scheduledJobId", scheduledJobId);
        data.put("runtimeRunId", runtimeRunId == null ? null : runtimeRunId.toString());
        data.put("completed", false);
        data.put("observationCount", 0);
        data.put("trace", trace());
        data.put("scheduledSafetyBlocked", true);
        data.put("failureType", failureType);
        data.put("rawPromptIncluded", false);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(data);
    }

    private Map<String, Object> details() {
        return new ScheduledAgentRuntimeSafetyBlockedDetails(
                scheduledJobId,
                runtimeRunId,
                sessionId,
                targetType,
                triggerType,
                failureType,
                safetyDetails
        ).toMap();
    }

    private static String safeText(String value) {
        return value == null ? null : AgentRuntimeRedactor.redactText(value);
    }

}
