package com.svedentsov.qa.orchestration.runtime;

import org.springframework.lang.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Типизированная модель трассы для агрегированного наблюдения параллельной делегации.
 */
record AgentParallelDelegationAggregateTraceDetails(
        UUID parentExecutionId,
        List<String> targets,
        List<AgentRuntimeObservation> observations,
        boolean approvalSatisfied,
        @Nullable String approvalId,
        int subtaskLength
) {

    AgentParallelDelegationAggregateTraceDetails {
        targets = targets == null
                ? List.of()
                : targets.stream()
                        .map(AgentRuntimeTraceTarget::safe)
                        .toList();
        observations = List.copyOf(observations == null ? List.of() : observations);
        approvalId = approvalId == null ? null : AgentRuntimeRedactor.redactText(approvalId);
        subtaskLength = Math.max(0, subtaskLength);
    }

    AgentRuntimeObservation.Status status() {
        if (pendingCount() > 0) {
            return AgentRuntimeObservation.Status.PENDING_APPROVAL;
        }
        return failureCount() > 0 ? AgentRuntimeObservation.Status.FAILURE : AgentRuntimeObservation.Status.SUCCESS;
    }

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("parallel", true);
        details.put("targets", targets);
        details.put("targetCount", targets.size());
        details.put("successCount", successCount());
        details.put("failureCount", failureCount());
        details.put("pendingCount", pendingCount());
        details.put("parentExecutionId", id(parentExecutionId));
        details.put("approvalSatisfied", approvalSatisfied);
        details.put("childResults", observations.stream()
                .map(observation -> new AgentParallelDelegationChildTraceDetails(observation).toMap())
                .toList());
        details.put("subtaskLength", subtaskLength);
        details.putAll(new AgentDelegationParentTraceDetails(false, true).toMap());
        if (approvalId != null && !approvalId.isBlank()) {
            details.put("approvalId", approvalId);
        }
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    private long successCount() {
        return observations.stream()
                .filter(observation -> observation.status() == AgentRuntimeObservation.Status.SUCCESS)
                .count();
    }

    private long pendingCount() {
        return observations.stream()
                .filter(observation -> observation.status() == AgentRuntimeObservation.Status.PENDING_APPROVAL)
                .count();
    }

    private long failureCount() {
        return observations.stream()
                .filter(observation -> observation.status() == AgentRuntimeObservation.Status.FAILURE)
                .count();
    }

    private String id(UUID value) {
        return value == null ? "" : value.toString();
    }
}
