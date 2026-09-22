package com.svedentsov.qa.pushquality.evaluatorquality.application;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

import static com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferencePort.Lease;

/**
 * DB-only state boundary for one native Golden run/dataset lifecycle. Exact
 * requests and responses remain in the dedicated inference journal; this
 * boundary stores only IDs, hashes, fenced ownership and transitions.
 */
public interface PushGoldenPipelineStageStatePort {
    Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");
    Pattern FAILURE_CODE = Pattern.compile("[A-Z][A-Z0-9_]{1,159}");

    enum Stage {
        SOURCE(3), IMPORT(4), ANNOTATION(6), ADJUDICATION(6), READINESS(7),
        MATERIALIZE(8), CONTROL(9), DECISION(10), MANIFEST(11);

        private final int rank;

        Stage(int rank) {
            this.rank = rank;
        }

        public int rank() {
            return rank;
        }
    }

    enum State {
        PENDING, IN_FLIGHT, SUCCEEDED, FAILED, UNKNOWN
    }

    record Attempt(
        UUID runId,
        UUID projectId,
        UUID goldenDatasetId,
        String evaluatorCode,
        Stage stage,
        int attempt,
        State state,
        String logicalOperationSha256,
        String inputSha256,
        String outputSha256,
        String failureCode,
        String workerId,
        UUID fencingToken,
        Long fenceGeneration,
        Instant leaseUntil,
        Instant heartbeatAt,
        long revision,
        Instant updatedAt,
        Instant completedAt
    ) {
        public Attempt {
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(goldenDatasetId, "goldenDatasetId");
            requireText(evaluatorCode, "evaluatorCode");
            Objects.requireNonNull(stage, "stage");
            if (attempt < 1 || attempt > 5) {
                throw new IllegalArgumentException("attempt must be between one and five");
            }
            Objects.requireNonNull(state, "state");
            requireHash(logicalOperationSha256, "logicalOperationSha256");
            requireHash(inputSha256, "inputSha256");
            if (outputSha256 != null) {
                requireHash(outputSha256, "outputSha256");
            }
            if (failureCode != null && !FAILURE_CODE.matcher(failureCode).matches()) {
                throw new IllegalArgumentException("failureCode must be a machine code");
            }
            if (revision < 1) {
                throw new IllegalArgumentException("revision must be positive");
            }
            Objects.requireNonNull(updatedAt, "updatedAt");
        }
    }

    /** Snapshots the current PostgreSQL import/source identity for a native target. */
    Mono<Void> bindInputSnapshot(Lease lease, UUID goldenDatasetId);

    /** Idempotently creates or resumes the next permitted durable stage attempt. */
    Mono<Attempt> start(Lease lease, UUID goldenDatasetId, Stage stage, String inputSha256);

    /** Extends only the currently fenced in-flight stage attempt for a dataset. */
    Mono<Void> heartbeat(Lease lease, UUID goldenDatasetId);

    Mono<Attempt> succeed(
        Lease lease,
        UUID goldenDatasetId,
        Stage stage,
        int attempt,
        String outputSha256
    );

    Mono<Attempt> fail(
        Lease lease,
        UUID goldenDatasetId,
        Stage stage,
        int attempt,
        String failureCode
    );

    /** A new fenced parent owner records an expired in-flight stage as UNKNOWN. */
    Mono<Attempt> recoverExpiredAsUnknown(
        Lease lease,
        UUID goldenDatasetId,
        Stage stage,
        int attempt,
        String failureCode
    );

    /**
     * Moves the same expired in-flight logical operation to a newer parent
     * fence. The caller must reconcile its canonical operation journal before
     * issuing any externally visible work.
     */
    Mono<Attempt> reclaimExpired(
        Lease lease,
        UUID goldenDatasetId,
        Stage stage,
        int attempt
    );

    Flux<Attempt> history(Lease lease, UUID goldenDatasetId);

    private static void requireHash(String value, String field) {
        if (value == null || !SHA256.matcher(value).matches()) {
            throw new IllegalArgumentException(field + " must be a lowercase SHA-256");
        }
    }

    private static void requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
    }
}
