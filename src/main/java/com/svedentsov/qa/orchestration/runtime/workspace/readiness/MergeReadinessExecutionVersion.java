package com.svedentsov.qa.orchestration.runtime.workspace.readiness;

import static com.svedentsov.qa.orchestration.runtime.workspace.readiness.ReadinessContracts.*;

/** Точная версия маршрута, плана и профиля, по которым выполнялся запуск. */
public record MergeReadinessExecutionVersion(
    int routeSchemaVersion,
    String routeDefinitionId,
    int routeDefinitionVersion,
    String routeDefinitionHash,
    String routeSnapshotHash,
    String planHash,
    String runtimeModeId,
    String runtimeModeFingerprint,
    String runtimeProfileHash
) {
    public MergeReadinessExecutionVersion {
        routeSchemaVersion = positive(routeSchemaVersion, "routeSchemaVersion");
        routeDefinitionId = text(routeDefinitionId, "routeDefinitionId", 160);
        routeDefinitionVersion = positive(routeDefinitionVersion, "routeDefinitionVersion");
        routeDefinitionHash = hash(routeDefinitionHash, "routeDefinitionHash");
        routeSnapshotHash = hash(routeSnapshotHash, "routeSnapshotHash");
        planHash = hash(planHash, "planHash");
        runtimeModeId = text(runtimeModeId, "runtimeModeId", 80);
        runtimeModeFingerprint = text(runtimeModeFingerprint, "runtimeModeFingerprint", 120);
        runtimeProfileHash = hash(runtimeProfileHash, "runtimeProfileHash");
    }
}
