package com.svedentsov.qa.orchestration.runtime.workspace.route;

/**
 * Ошибка закрытой проверки определения или снимка маршрута.
 */
public final class WorkspaceRouteValidationException extends IllegalStateException {
    private final String reasonCode;

    public WorkspaceRouteValidationException(String reasonCode, String message) {
        super(message);
        this.reasonCode = reasonCode == null ? "ROUTE_VALIDATION_FAILED" : reasonCode;
    }

    public String reasonCode() {
        return reasonCode;
    }
}
