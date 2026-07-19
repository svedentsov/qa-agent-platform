package com.svedentsov.qa.orchestration.runtime.schedule;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Детали события трассы, которым плановый запуск дополняет трассу траектории.
 */
record ScheduledAgentRuntimeTrajectoryTraceDetails(
        Long scheduledJobId,
        UUID runtimeRunId,
        boolean success,
        boolean completed,
        String runtimeStatus,
        String targetType,
        String triggerType,
        Map<String, Object> reliabilityMetadata
) {

    ScheduledAgentRuntimeTrajectoryTraceDetails(
            Long scheduledJobId,
            UUID runtimeRunId,
            boolean success,
            boolean completed,
            String targetType,
            String triggerType,
            Map<String, Object> reliabilityMetadata
    ) {
        this(
                scheduledJobId,
                runtimeRunId,
                success,
                completed,
                null,
                targetType,
                triggerType,
                reliabilityMetadata
        );
    }

    ScheduledAgentRuntimeTrajectoryTraceDetails {
        reliabilityMetadata = AgentRuntimeImmutableMaps.copyNestedNullableValues(reliabilityMetadata);
    }

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>(reliabilityMetadata);
        // Метаданные надежности являются дополнительными; нижележащие ключи события траектории являются основными.
        details.put("scheduledJobId", scheduledJobId);
        details.put("runtimeRunId", runtimeRunId == null ? null : runtimeRunId.toString());
        details.put("success", success);
        details.put("completed", completed);
        details.put("runtimeStatus", runtimeStatus);
        details.put("skipMemory", true);
        details.put("targetType", targetType);
        details.put("triggerType", triggerType);
        return AgentRuntimeRedactor.redactNullableMap(details);
    }
}
