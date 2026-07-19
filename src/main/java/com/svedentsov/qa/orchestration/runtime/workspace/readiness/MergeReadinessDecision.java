package com.svedentsov.qa.orchestration.runtime.workspace.readiness;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.readiness.ReadinessContracts.*;

/** Неизменяемый и воспроизводимый итог проверки готовности к ручному слиянию. */
public record MergeReadinessDecision(
    UUID decisionId,
    UUID workspaceId,
    UUID runId,
    int schemaVersion,
    MergeReadinessStatus status,
    boolean readyForManualMerge,
    boolean automaticMergeEnabled,
    String automaticMergePolicy,
    List<MergeReadinessReasonCode> reasons,
    String inputFingerprint,
    String decisionHash,
    MergeReadinessExecutionVersion executionVersion,
    Optional<MergeReadinessScmVersion> scmVersion,
    String snapshotJson,
    String idempotencyKey,
    String requestedBy,
    Instant evaluatedAt,
    Instant createdAt
) {
    public static final String AUTO_MERGE_POLICY = "DISABLED_UNTIL_GA";

    public MergeReadinessDecision {
        decisionId = uuid(decisionId, "decisionId");
        workspaceId = uuid(workspaceId, "workspaceId");
        runId = uuid(runId, "runId");
        schemaVersion = positive(schemaVersion, "schemaVersion");
        status = java.util.Objects.requireNonNull(status, "status");
        automaticMergePolicy = text(automaticMergePolicy, "automaticMergePolicy", 80);
        reasons = List.copyOf(reasons == null ? List.of() : reasons);
        inputFingerprint = hash(inputFingerprint, "inputFingerprint");
        decisionHash = hash(decisionHash, "decisionHash");
        executionVersion = java.util.Objects.requireNonNull(executionVersion, "executionVersion");
        scmVersion = scmVersion == null ? Optional.empty() : scmVersion;
        snapshotJson = text(snapshotJson, "snapshotJson", 4_194_304);
        idempotencyKey = text(idempotencyKey, "idempotencyKey", 160);
        requestedBy = text(requestedBy, "requestedBy", 160);
        evaluatedAt = instant(evaluatedAt, "evaluatedAt");
        createdAt = instant(createdAt, "createdAt");
        if (automaticMergeEnabled || !AUTO_MERGE_POLICY.equals(automaticMergePolicy)) {
            throw new IllegalArgumentException("Автоматическое слияние запрещено до общей готовности продукта");
        }
        if (readyForManualMerge != status.readyForManualMerge()) {
            throw new IllegalArgumentException("Флаг ручного слияния не совпадает с итоговым состоянием");
        }
        if ((status == MergeReadinessStatus.READY) != reasons.isEmpty()) {
            throw new IllegalArgumentException("Готовое решение не имеет причин блокировки, остальные решения обязаны их иметь");
        }
        if (reasons.stream().anyMatch(java.util.Objects::isNull)
            || new HashSet<>(reasons).size() != reasons.size()) {
            throw new IllegalArgumentException("Причины решения должны быть непустыми и уникальными");
        }
    }
}
