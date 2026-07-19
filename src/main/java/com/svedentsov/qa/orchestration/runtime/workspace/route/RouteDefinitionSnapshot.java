package com.svedentsov.qa.orchestration.runtime.workspace.route;

/**
 * Минимальные данные, позволяющие проверить замороженное определение маршрута.
 */
public record RouteDefinitionSnapshot(
    WorkspaceJourney journey,
    int schemaVersion,
    String definitionId,
    int definitionVersion,
    String definitionHash,
    RouteDefinitionIntegrity integrity
) {
    public RouteDefinitionSnapshot {
        definitionId = definitionId == null ? "" : definitionId.trim();
        definitionHash = definitionHash == null ? "" : definitionHash.trim().toLowerCase(java.util.Locale.ROOT);
        integrity = integrity == null ? RouteDefinitionIntegrity.LEGACY_UNVERIFIED : integrity;
    }

    public static RouteDefinitionSnapshot verified(RouteDefinition definition, RouteDefinitionHasher hasher) {
        return new RouteDefinitionSnapshot(
            definition.journey(),
            definition.schemaVersion(),
            definition.definitionId(),
            definition.definitionVersion(),
            hasher.hash(definition),
            RouteDefinitionIntegrity.VERIFIED
        );
    }

    public static RouteDefinitionSnapshot legacyUnverified(String routeKey) {
        String id = routeKey == null || routeKey.isBlank() ? "legacy-route" : "legacy-" + routeKey.trim().toLowerCase(java.util.Locale.ROOT);
        return new RouteDefinitionSnapshot(null, 0, id, 0, "", RouteDefinitionIntegrity.LEGACY_UNVERIFIED);
    }

    public static RouteDefinitionSnapshot notApplicable() {
        return new RouteDefinitionSnapshot(null, 0, "direct-answer", 0, "", RouteDefinitionIntegrity.NOT_APPLICABLE);
    }

    public boolean verified() {
        return integrity == RouteDefinitionIntegrity.VERIFIED;
    }
}
