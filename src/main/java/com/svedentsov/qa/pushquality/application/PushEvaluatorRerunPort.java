package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorRerunContracts.ClaimedTarget;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRerunContracts.Operation;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRerunContracts.Result;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRerunContracts.Retry;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/** Durable, idempotent operation and lease-fenced target queue boundary. */
public interface PushEvaluatorRerunPort {

    Mono<Operation> create(Create command);

    Mono<Operation> findReplay(
        UUID projectId,
        UUID sourceRunId,
        String idempotencyKeyHash,
        String requestFingerprint,
        long generation
    );

    Mono<Operation> find(UUID projectId, UUID sourceRunId, UUID operationId);

    Mono<ClaimedTarget> claimNext(
        String leaseOwner,
        Instant claimedAt,
        Duration leaseDuration
    );

    Mono<Integer> expireDueTargets(Instant expiredAt, int limit);

    Mono<PinnedEvaluator> findPinnedEvaluator(
        UUID projectId,
        UUID sourceRunId,
        UUID operationId
    );

    Mono<Boolean> renewLease(
        ClaimedTarget target,
        Instant renewedAt,
        Duration leaseDuration
    );

    Mono<Boolean> complete(ClaimedTarget target, Result result);

    Mono<Boolean> scheduleRetry(ClaimedTarget target, Retry retry);

    Mono<Boolean> fail(ClaimedTarget target, String failureCode, Instant failedAt);

    Mono<PushWorkerLeaseMetricsPort.QueueSnapshot> queueSnapshot();

    record Create(
        UUID operationId,
        UUID approvalId,
        UUID projectId,
        UUID sourceRunId,
        String evaluatorCode,
        String idempotencyKeyHash,
        String requestFingerprint,
        long generation,
        String actorId,
        Instant occurredAt,
        Instant approvalExpiresAt,
        PinnedEvaluator pinnedEvaluator
    ) {
        public Create {
            java.util.Objects.requireNonNull(operationId, "operationId");
            java.util.Objects.requireNonNull(approvalId, "approvalId");
            java.util.Objects.requireNonNull(projectId, "projectId");
            java.util.Objects.requireNonNull(sourceRunId, "sourceRunId");
            evaluatorCode = com.svedentsov.qa.pushquality.domain
                .PushEvaluatorRerunContracts.evaluatorCode(evaluatorCode);
            requireHash(idempotencyKeyHash, "idempotencyKeyHash");
            requireHash(requestFingerprint, "requestFingerprint");
            if (generation < 0 || generation > 999_999_999L) {
                throw new IllegalArgumentException("generation is invalid");
            }
            actorId = required(actorId, "actorId", 200);
            java.util.Objects.requireNonNull(occurredAt, "occurredAt");
            java.util.Objects.requireNonNull(approvalExpiresAt, "approvalExpiresAt");
            pinnedEvaluator = java.util.Objects.requireNonNull(pinnedEvaluator, "pinnedEvaluator");
            if (!pinnedEvaluator.evaluatorCode().equals(evaluatorCode)
                || !pinnedEvaluator.projectId().equals(projectId)) {
                throw new IllegalArgumentException("pinned evaluator differs from request");
            }
            if (!approvalExpiresAt.isAfter(occurredAt)) {
                throw new IllegalArgumentException("approval expiry must follow creation");
            }
        }

        private static void requireHash(String value, String field) {
            if (value == null || !value.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException(field + " must be SHA-256");
            }
        }

        private static String required(String value, String field, int limit) {
            String normalized = value == null ? null : value.trim();
            if (normalized == null || normalized.isEmpty()
                || normalized.length() > limit
                || normalized.codePoints().anyMatch(Character::isISOControl)) {
                throw new IllegalArgumentException(field + " is invalid");
            }
            return normalized;
        }
    }

    record PinnedEvaluator(
        UUID projectId,
        String evaluatorCode,
        UUID evaluatorVersionId,
        int evaluatorVersion,
        String definitionDigest,
        String configFingerprint,
        PushEvaluatorExecutionMaterial material,
        PushSemanticBatchVersions taskVersions
    ) {
        public PinnedEvaluator {
            java.util.Objects.requireNonNull(projectId, "projectId");
            evaluatorCode = com.svedentsov.qa.pushquality.domain
                .PushEvaluatorRerunContracts.evaluatorCode(evaluatorCode);
            java.util.Objects.requireNonNull(evaluatorVersionId, "evaluatorVersionId");
            if (evaluatorVersion < 1) throw new IllegalArgumentException("evaluatorVersion must be positive");
            requireHash(definitionDigest, "definitionDigest");
            requireHash(configFingerprint, "configFingerprint");
            material = java.util.Objects.requireNonNull(material, "material");
            taskVersions = java.util.Objects.requireNonNull(taskVersions, "taskVersions");
            if (material.bindings().size() != 1 || !material.projectId().equals(projectId)
                || !material.bindings().getFirst().evaluatorCode().equals(evaluatorCode)
                || !material.bindings().getFirst().evaluatorVersionId().equals(evaluatorVersionId)
                || material.bindings().getFirst().evaluatorVersion() != evaluatorVersion
                || !material.bindings().getFirst().definitionDigest().equals(definitionDigest)) {
                throw new IllegalArgumentException("material must pin one exact evaluator binding");
            }
        }
    }

    private static void requireHash(String value, String field) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(field + " must be SHA-256");
        }
    }
}
