package com.svedentsov.qa.orchestration.runtime.workspace.route;

/**
 * Результат проверки происхождения снимка определения маршрута.
 */
public enum RouteDefinitionIntegrity {
    VERIFIED,
    LEGACY_UNVERIFIED,
    INVALID,
    NOT_APPLICABLE
}
