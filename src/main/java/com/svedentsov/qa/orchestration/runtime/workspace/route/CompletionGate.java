package com.svedentsov.qa.orchestration.runtime.workspace.route;

import java.util.List;

/**
 * Условия, без которых маршрут не может считаться завершённым.
 */
public record CompletionGate(
    int schemaVersion,
    List<String> requiredEvidenceIds,
    boolean allStepsRequired,
    boolean approvalRequired,
    boolean executionReceiptRequired,
    boolean failClosed
) {
    public CompletionGate {
        if (schemaVersion < 1) {
            throw new IllegalArgumentException("Версия схемы условия завершения должна быть положительной");
        }
        requiredEvidenceIds = List.copyOf(requiredEvidenceIds == null ? List.of() : requiredEvidenceIds);
        if (!failClosed) {
            throw new IllegalArgumentException("Маршрут рабочей области обязан завершаться по закрытому правилу");
        }
    }
}
