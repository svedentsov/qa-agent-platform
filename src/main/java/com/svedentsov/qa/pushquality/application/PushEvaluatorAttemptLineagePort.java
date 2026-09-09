package com.svedentsov.qa.pushquality.application;

import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Exact, metadata-only subjects reserved before dispatch and validated result membership. */
public interface PushEvaluatorAttemptLineagePort {
    Mono<Void> reserve(Reservation reservation);

    /** Only the validated output capability may publish result membership. */
    Mono<Void> record(ValidatedSemanticStageResultWrite write);

    /** Publish persisted-result metadata and its membership in the same database transaction. */
    Mono<PushSemanticBatchMetadataPort.StageMetadataWriteResult> publishWithMembership(
        ValidatedSemanticStageResultWrite write,
        Mono<PushSemanticBatchMetadataPort.StageMetadataWriteResult> publication
    );

    record Reservation(UUID projectId, UUID runId, UUID semanticBatchId, UUID attemptId,
                       List<Subject> subjects) {
        public Reservation {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(semanticBatchId, "semanticBatchId");
            Objects.requireNonNull(attemptId, "attemptId");
            subjects = List.copyOf(subjects);
            if (subjects.isEmpty() || subjects.size() > 8
                || subjects.stream().map(Subject::itemRef).distinct().count() != subjects.size()
                || subjects.stream().map(subject -> subject.rowEvaluationId() + ":" + subject.evaluatorCode())
                    .distinct().count() != subjects.size()) {
                throw new IllegalArgumentException("Attempt subject manifest is invalid");
            }
        }
    }

    record Subject(UUID rowEvaluationId, String evaluatorCode, String itemRef, String contentHash) {
        public Subject {
            Objects.requireNonNull(rowEvaluationId, "rowEvaluationId");
            if (evaluatorCode == null || !evaluatorCode.matches("[A-Z][A-Z0-9_]{2,159}")
                || itemRef == null || !itemRef.matches("[A-Za-z0-9][A-Za-z0-9._:-]{0,159}")
                || contentHash == null || !contentHash.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException("Attempt subject identity is invalid");
            }
        }
    }
}
