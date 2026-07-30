package com.svedentsov.qa.pushquality.application;

import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Durable two-phase publication contract for deterministic evaluation batches.
 *
 * <p>The staging write contains only immutable derived facts and never owns the
 * run or job row locks. The committer is the sole publication boundary and
 * revalidates the live claim before promoting those facts.</p>
 */
public final class PushEvaluationBatchPorts {

    private PushEvaluationBatchPorts() {
    }

    @FunctionalInterface
    public interface EvaluationBatchStagingStore {

        Mono<StagedEvaluationBatch> stage(EvaluationBatchStageCommand command);
    }

    @FunctionalInterface
    public interface FencedBatchCommitter {

        Mono<BatchCommitReceipt> promote(StagedEvaluationBatch batch);
    }

    public record EvaluationBatchStageCommand(
            UUID batchId,
            UUID projectId,
            UUID runId,
            String leaseOwner,
            UUID leaseToken,
            int previousCheckpoint,
            int nextCheckpoint,
            int rowCount,
            String payloadHash,
            String canonicalPayload
    ) {

        public EvaluationBatchStageCommand {
            Objects.requireNonNull(batchId, "batchId");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            leaseOwner = required(leaseOwner, "leaseOwner", 160);
            Objects.requireNonNull(leaseToken, "leaseToken");
            if (previousCheckpoint < 0
                    || nextCheckpoint <= previousCheckpoint
                    || rowCount != nextCheckpoint - previousCheckpoint
                    || rowCount > 500) {
                throw new IllegalArgumentException(
                        "invalid evaluation batch checkpoint range"
                );
            }
            if (payloadHash == null
                    || !payloadHash.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException(
                        "payloadHash must be SHA-256"
                );
            }
            if (canonicalPayload == null || canonicalPayload.isBlank()) {
                throw new IllegalArgumentException(
                        "canonicalPayload is required"
                );
            }
        }
    }

    public record StagedEvaluationBatch(
            UUID batchId,
            UUID projectId,
            UUID runId,
            int previousCheckpoint,
            int nextCheckpoint,
            int rowCount,
            String payloadHash,
            boolean replay,
            Instant createdAt,
            Instant expiresAt
    ) {

        public StagedEvaluationBatch {
            Objects.requireNonNull(batchId, "batchId");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            if (previousCheckpoint < 0
                    || nextCheckpoint <= previousCheckpoint
                    || rowCount != nextCheckpoint - previousCheckpoint
                    || rowCount > 500) {
                throw new IllegalArgumentException(
                        "invalid staged evaluation batch range"
                );
            }
            if (payloadHash == null
                    || !payloadHash.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException(
                        "payloadHash must be SHA-256"
                );
            }
            Objects.requireNonNull(createdAt, "createdAt");
            Objects.requireNonNull(expiresAt, "expiresAt");
            if (expiresAt.isBefore(createdAt)) {
                throw new IllegalArgumentException(
                        "staged evaluation batch expiry is invalid"
                );
            }
        }
    }

    public record BatchCommitReceipt(
            UUID batchId,
            UUID projectId,
            UUID runId,
            int previousCheckpoint,
            int nextCheckpoint,
            int promotedRows,
            boolean replay,
            Duration lockWait,
            Duration transactionDuration,
            Duration leaseRemaining,
            Instant promotedAt
    ) {

        public BatchCommitReceipt {
            Objects.requireNonNull(batchId, "batchId");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            if (previousCheckpoint < 0
                    || nextCheckpoint <= previousCheckpoint
                    || promotedRows != nextCheckpoint - previousCheckpoint
                    || promotedRows > 500) {
                throw new IllegalArgumentException(
                        "invalid evaluation batch commit receipt"
                );
            }
            lockWait = nonNegative(lockWait, "lockWait");
            transactionDuration = nonNegative(
                    transactionDuration,
                    "transactionDuration"
            );
            leaseRemaining = nonNegative(
                    leaseRemaining,
                    "leaseRemaining"
            );
            Objects.requireNonNull(promotedAt, "promotedAt");
        }
    }

    private static Duration nonNegative(Duration value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isNegative()) {
            throw new IllegalArgumentException(name + " must not be negative");
        }
        return value;
    }

    private static String required(
            String value,
            String name,
            int maximumLength
    ) {
        if (value == null
                || value.isBlank()
                || value.trim().length() > maximumLength) {
            throw new IllegalArgumentException(name + " is required and bounded");
        }
        return value.trim();
    }
}
