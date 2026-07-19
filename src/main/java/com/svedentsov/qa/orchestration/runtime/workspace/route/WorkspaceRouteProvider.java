package com.svedentsov.qa.orchestration.runtime.workspace.route;

/**
 * Поставщик одного версионированного сквозного маршрута.
 */
public interface WorkspaceRouteProvider {
    WorkspaceJourney journey();

    RouteDefinition definition();
}
