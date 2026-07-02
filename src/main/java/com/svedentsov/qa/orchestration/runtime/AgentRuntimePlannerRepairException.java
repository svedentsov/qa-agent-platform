package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Восстанавливаемая ошибка планировщика, которая превращается в наблюдение для шага восстановления.
 */
public class AgentRuntimePlannerRepairException extends RuntimeException {

    private final AgentRuntimeObservation observation;

    public AgentRuntimePlannerRepairException(String summary, Map<String, Object> details) {
        super(summary);
        this.observation = new AgentRuntimeObservation(
                "RUNTIME_PLANNER_REPAIR",
                AgentRuntimeObservation.Status.FAILURE,
                summary,
                safeDetails(details),
                "tool",
                "RUNTIME_PLANNER_REPAIR",
                repairMessage(summary, details)
        );
    }

    public AgentRuntimeObservation observation() {
        return observation;
    }

    private static Map<String, Object> safeDetails(Map<String, Object> raw) {
        Map<String, Object> details = new LinkedHashMap<>(AgentRuntimeImmutableMaps.copyNonNullValues(raw));
        details.put("repairable", true);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    private static String repairMessage(String summary, Map<String, Object> details) {
        StringBuilder message = new StringBuilder();
        message.append("Предыдущее решение планировщика некорректно и должно быть исправлено. ");
        message.append(summary == null || summary.isBlank() ? "Верни корректное решение агентского режима." : summary);
        if (details != null && details.get("allowedTargets") != null) {
            message.append(" Разрешенные цели: ").append(details.get("allowedTargets"));
        }
        return message.toString();
    }
}
