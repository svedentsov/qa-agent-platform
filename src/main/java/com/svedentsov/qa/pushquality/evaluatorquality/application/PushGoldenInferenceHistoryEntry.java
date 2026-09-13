package com.svedentsov.qa.pushquality.evaluatorquality.application;

import java.time.Instant;
import java.util.UUID;

/** Read-only history is distinct from an executable operation and cannot grant dispatch ownership. */
public record PushGoldenInferenceHistoryEntry(UUID id, UUID goldenDatasetId, String evaluatorCode,
    UUID evaluatorVersionId, String stage, String role, int attempt, PushGoldenInferencePort.Settings settings,
    String state, String failureCode, String fingerprint, long revision, Instant createdAt, Instant updatedAt,
    Origin origin, boolean requestAvailable, Boolean responseAvailable, String requestMissingReason) {
    public static final int MAX_LIMIT = 200;
    public enum Origin { PLATFORM_EXECUTION, RECORDED_CALL }
    public record Boundary(Instant createdAt, UUID id) { }

    public static PushGoldenInferenceHistoryEntry from(PushGoldenInferencePort.Operation operation) {
        var binding = operation.binding();
        return new PushGoldenInferenceHistoryEntry(operation.id(), binding.goldenDatasetId(), binding.evaluatorCode(),
            binding.evaluatorVersionId(), binding.stage(), binding.role(), binding.attempt(), operation.settings(),
            operation.state().name(), operation.failureCode(), operation.fingerprint(), operation.revision(),
            operation.createdAt(), operation.updatedAt(), Origin.PLATFORM_EXECUTION, true,
            operation.state() == PushGoldenInferencePort.State.SUCCEEDED ? Boolean.TRUE : null, null);
    }
}
