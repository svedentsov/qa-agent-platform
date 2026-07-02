package com.svedentsov.qa.orchestration.runtime;

import java.util.Map;

/**
 * Внутренний DTO решения нативного для модели планировщика до проверки по каталогу.
 */
public record AgentRuntimePlannerDecisionDto(
        String type,
        String target,
        Map<String, Object> arguments,
        String rationale
) {

    public AgentRuntimePlannerDecisionDto {
        arguments = AgentRuntimeImmutableMaps.copyNestedNullableValues(arguments);
    }
}
