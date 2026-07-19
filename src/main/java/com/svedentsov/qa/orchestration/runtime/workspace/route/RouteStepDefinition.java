package com.svedentsov.qa.orchestration.runtime.workspace.route;

import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRouteRole;

import java.util.List;
import java.util.Locale;

/**
 * Неизменяемое описание одного шага маршрута.
 */
public record RouteStepDefinition(
    String stepId,
    String parentStepId,
    String agentId,
    AgentTaskWorkspaceRouteRole role,
    String displayName,
    String reasonRu,
    List<RequiredCapability> requiredCapabilities,
    List<RequiredEvidence> producedEvidence
) {
    public RouteStepDefinition {
        if (stepId == null || stepId.isBlank()) {
            throw new IllegalArgumentException("Нужно указать id шага маршрута");
        }
        if (agentId == null || agentId.isBlank()) {
            throw new IllegalArgumentException("Нужно указать агента шага маршрута");
        }
        if (role == null) {
            throw new IllegalArgumentException("Нужно указать роль шага маршрута");
        }
        stepId = stepId.trim().toLowerCase(Locale.ROOT);
        parentStepId = normalizeNullable(parentStepId);
        agentId = agentId.trim().toLowerCase(Locale.ROOT);
        displayName = clean(displayName, stepId);
        reasonRu = clean(reasonRu, "Шаг должен создать проверяемый результат.");
        requiredCapabilities = List.copyOf(requiredCapabilities == null ? List.of() : requiredCapabilities);
        producedEvidence = List.copyOf(producedEvidence == null ? List.of() : producedEvidence);
    }

    private static String normalizeNullable(String value) {
        return value == null || value.isBlank() ? null : value.trim().toLowerCase(Locale.ROOT);
    }

    private static String clean(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }
}
