package com.svedentsov.qa.orchestration.runtime.workspace.route;

import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRouteAlternative;
import com.svedentsov.qa.orchestration.runtime.workspace.RouteOutcomeDescriptor;

import java.util.List;
import java.util.Locale;

/**
 * Версионированный контракт сквозного маршрута рабочей области.
 */
public record RouteDefinition(
    int schemaVersion,
    String definitionId,
    int definitionVersion,
    WorkspaceJourney journey,
    String title,
    String summary,
    double confidence,
    List<RouteStepDefinition> steps,
    CompletionGate completionGate,
    List<AgentTaskWorkspaceRouteAlternative> alternatives,
    RouteOutcomeDescriptor outcome
) {
    public static final int CURRENT_SCHEMA_VERSION = 1;

    public RouteDefinition {
        if (schemaVersion < 1) {
            throw new IllegalArgumentException("Версия схемы маршрута должна быть положительной");
        }
        if (definitionId == null || definitionId.isBlank()) {
            throw new IllegalArgumentException("Нужно указать id определения маршрута");
        }
        if (definitionVersion < 1) {
            throw new IllegalArgumentException("Версия определения маршрута должна быть положительной");
        }
        if (journey == null) {
            throw new IllegalArgumentException("Нужно указать сквозной сценарий маршрута");
        }
        definitionId = definitionId.trim().toLowerCase(Locale.ROOT);
        title = clean(title, definitionId);
        summary = clean(summary, "Маршрут доступен только как проверяемый план.");
        if (!Double.isFinite(confidence) || confidence < 0.0 || confidence > 1.0) {
            throw new IllegalArgumentException("Уверенность маршрута должна находиться в диапазоне 0..1");
        }
        steps = List.copyOf(steps == null ? List.of() : steps);
        if (completionGate == null) {
            throw new IllegalArgumentException("Нужно указать правило завершения маршрута");
        }
        alternatives = List.copyOf(alternatives == null ? List.of() : alternatives);
        outcome = outcome == null ? RouteOutcomeDescriptor.empty() : outcome;
    }

    public String versionedId() {
        return definitionId + "@" + definitionVersion;
    }

    private static String clean(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }
}
