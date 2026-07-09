package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Детали результата одного дочернего агента внутри параллельной делегации.
 */
final record AgentParallelChildObservationDetails(
        Map<String, Object> baseDetails,
        int parallelChildIndex,
        int parallelTargetCount
) {

    AgentParallelChildObservationDetails {
        baseDetails = AgentRuntimeImmutableMaps.copyNestedNullableValues(
                AgentRuntimeRedactor.redactNullableMap(baseDetails)
        );
    }

    static AgentParallelChildObservationDetails from(AgentRuntimeObservation observation, int index, int targetCount) {
        return new AgentParallelChildObservationDetails(
                observation == null ? Map.of() : observation.details(),
                index,
                targetCount
        );
    }

    static Map<String, Object> failure(
            String target,
            UUID parentExecutionId,
            UUID childExecutionId,
            Throwable error,
            int index,
            int targetCount
    ) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put(AgentRuntimeContextKeys.TARGET, AgentRuntimeTraceTarget.safe(target));
        details.put(AgentRuntimeContextKeys.PARENT_EXECUTION_ID, id(parentExecutionId));
        details.put(AgentRuntimeContextKeys.CHILD_EXECUTION_ID, id(childExecutionId));
        details.put("errorType", error == null ? "Неизвестный тип ошибки" : error.getClass().getSimpleName());
        return new AgentParallelChildObservationDetails(details, index, targetCount).toMap();
    }

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>(baseDetails);
        details.computeIfPresent(
                AgentRuntimeContextKeys.TARGET,
                (key, value) -> AgentRuntimeTraceTarget.safe(AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(value))
        );
        details.put("parallel", true);
        details.put("parallelChildIndex", parallelChildIndex);
        details.put("parallelTargetCount", parallelTargetCount);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    private static String id(UUID value) {
        return value == null ? "" : value.toString();
    }
}
