package com.svedentsov.qa.orchestration.runtime;

import java.util.Map;

/**
 * Planner-visible снимок одного observation.
 *
 * <p>В промпт попадает короткая форма сводки/сообщения, а сырые детали
 * наблюдения остаются за пределами контекста нативного для модели планировщика.</p>
 */
record AgentRuntimePromptObservationView(
        String capabilityName,
        String status,
        String summary,
        Map<String, Object> message
) {

    AgentRuntimePromptObservationView {
        capabilityName = textOrEmpty(capabilityName);
        status = textOrEmpty(status);
        summary = textOrEmpty(summary);
        message = AgentRuntimeImmutableMaps.copyNestedNullableValues(message);
    }

    static AgentRuntimePromptObservationView from(AgentRuntimeObservation observation) {
        return new AgentRuntimePromptObservationView(
                observation == null ? "" : observation.capabilityName(),
                observation == null || observation.status() == null ? "" : observation.status().name(),
                observation == null ? "" : observation.summary(),
                observation == null ? Map.of() : observation.plannerMessageLike()
        );
    }

    private static String textOrEmpty(String value) {
        return value == null ? "" : value;
    }
}
