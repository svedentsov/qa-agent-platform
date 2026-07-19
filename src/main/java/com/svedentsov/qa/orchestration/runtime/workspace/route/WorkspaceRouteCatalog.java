package com.svedentsov.qa.orchestration.runtime.workspace.route;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;

/**
 * Каталог типизированных определений J1-J7.
 */
@Component
public final class WorkspaceRouteCatalog {
    private final List<WorkspaceRouteProvider> providers;

    @Autowired
    public WorkspaceRouteCatalog(List<WorkspaceRouteProvider> providers) {
        this.providers = List.copyOf(providers == null ? List.of() : providers).stream()
            .sorted(Comparator.comparing(provider -> provider.journey().name()))
            .toList();
    }

    public WorkspaceRouteCatalog() {
        this(defaultProviders());
    }

    public Collection<WorkspaceRouteProvider> providers() {
        return providers;
    }

    public List<RouteDefinition> definitions() {
        return providers.stream().map(WorkspaceRouteProvider::definition).toList();
    }

    public RouteDefinition required(WorkspaceJourney journey) {
        List<RouteDefinition> matches = providers.stream()
            .filter(provider -> provider.journey() == journey)
            .map(WorkspaceRouteProvider::definition)
            .toList();
        if (matches.size() != 1) {
            throw new WorkspaceRouteValidationException(
                matches.isEmpty() ? "ROUTE_DEFINITION_MISSING" : "DUPLICATE_JOURNEY_PROVIDER",
                "Для сценария " + journey + " ожидалось одно определение, найдено: " + matches.size()
            );
        }
        return matches.getFirst();
    }

    public static List<WorkspaceRouteProvider> defaultProviders() {
        return Arrays.asList(
            new RequirementsToTestsRouteProvider(),
            new ImpactRegressionRouteProvider(),
            new FailureTriageRouteProvider(),
            new ExploratoryUiRouteProvider(),
            new SecurityReviewRouteProvider(),
            new TestDataRouteProvider(),
            new ReleaseGateRouteProvider()
        );
    }
}
