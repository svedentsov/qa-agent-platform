package com.svedentsov.qa.pushquality.application;

import reactor.core.publisher.Flux;
import java.util.UUID;

/** Metadata only. Caller authorizes project and resolves the exact approved control run first. */
public interface PushEvaluatorControlSubjectsPort {
    Flux<SubjectAttempt> subjects(UUID projectId, UUID testRunId, UUID evaluatorVersionId);

    /** One row per item/attempt, including an item with no recorded attempt. No missing-data fallback. */
    record SubjectAttempt(UUID itemId, int ordinal, UUID operationalRunId, UUID rowId,
                          UUID rowEvaluationId, UUID batchId, UUID attemptId, String attemptStatus,
                          boolean exactResultCompleted, String itemRef, String evaluatorCode) {
        public SubjectAttempt(UUID itemId, int ordinal, UUID operationalRunId, UUID rowId,
            UUID rowEvaluationId, UUID batchId, UUID attemptId, String attemptStatus, boolean exactResultCompleted) {
            this(itemId, ordinal, operationalRunId, rowId, rowEvaluationId, batchId, attemptId, attemptStatus,
                exactResultCompleted, null, null);
        }
        public SubjectAttempt(UUID itemId, int ordinal, UUID operationalRunId, UUID rowId,
            UUID rowEvaluationId, UUID batchId, UUID attemptId, String attemptStatus) {
            this(itemId, ordinal, operationalRunId, rowId, rowEvaluationId, batchId, attemptId, attemptStatus, false);
        }
    }
}
