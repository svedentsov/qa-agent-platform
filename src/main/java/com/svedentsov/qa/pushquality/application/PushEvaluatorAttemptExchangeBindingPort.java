package com.svedentsov.qa.pushquality.application;

import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Metadata only. The caller must authorize the exact subject before resolving its physical call. */
public interface PushEvaluatorAttemptExchangeBindingPort {
    /** Retains run, batch and participating source SHARE locks until the caller's transaction ends. */
    Mono<Binding> find(Selection selection);

    /** Read the physical exchange once against its saved attribution/rate-card pins. */
    Mono<PushEvaluatorAttemptExchangeView.Cost> findCost(Selection selection);

    record Selection(UUID projectId, String evaluatorCode, UUID evaluatorVersionId, UUID runId,
                     UUID attemptId, String memberId, UUID rowEvaluationId, UUID rowId, int rowNumber) {
        public Selection {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(evaluatorVersionId, "evaluatorVersionId");
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(attemptId, "attemptId");
            Objects.requireNonNull(rowEvaluationId, "rowEvaluationId");
            Objects.requireNonNull(rowId, "rowId");
            if (evaluatorCode == null || !evaluatorCode.matches("[A-Z][A-Z0-9_]{2,159}")
                || memberId == null || !memberId.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}") || rowNumber < 1) {
                throw new IllegalArgumentException("Invalid exchange selection");
            }
        }
    }

    enum Visibility { AVAILABLE, EXPIRED, DELETED, UNAVAILABLE }

    record Binding(Selection selection, UUID semanticBatchId, UUID physicalExchangeId, String taskType,
                   String attemptStatus, Instant startedAt, Instant completedAt, int subjectCount,
                   Instant expiresAt, Visibility visibility) {
        public Binding {
            Objects.requireNonNull(selection, "selection");
            Objects.requireNonNull(semanticBatchId, "semanticBatchId");
            Objects.requireNonNull(physicalExchangeId, "physicalExchangeId");
            Objects.requireNonNull(taskType, "taskType");
            Objects.requireNonNull(attemptStatus, "attemptStatus");
            Objects.requireNonNull(startedAt, "startedAt");
            Objects.requireNonNull(expiresAt, "expiresAt");
            Objects.requireNonNull(visibility, "visibility");
            if (subjectCount < 1 || subjectCount > 8) throw new IllegalArgumentException("Invalid exchange subject count");
        }

        /** Status/visibility may change; the immutable physical composition must not. */
        public boolean sameIdentity(Binding other) {
            return selection.equals(other.selection) && semanticBatchId.equals(other.semanticBatchId)
                && physicalExchangeId.equals(other.physicalExchangeId) && taskType.equals(other.taskType)
                && subjectCount == other.subjectCount && startedAt.equals(other.startedAt);
        }
    }
}
