package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushQualityAuditPort;
import com.svedentsov.qa.pushquality.application.port.audit.PushRowEvaluationAuditPort;
import com.svedentsov.qa.pushquality.application
        .PushQualityAuditReceiptBoundary;
import com.svedentsov.qa.pushquality.domain
        .PushEvaluationQueryContracts.RowEvaluationStatus;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .CommandType;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .Completion;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .CreateCommand;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .EvaluationMode;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .RetryCommand;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.infrastructure
        .PushRowEvaluationPersistenceStores.AuditOutboxWriter;

/**
 * Writes the audit receipt and audit event inside the facade-owned transaction.
 */
final class PostgresPushRowEvaluationAuditOutboxWriter
        implements AuditOutboxWriter {

    private final PushRowEvaluationAuditPort audit;
    private final PushQualityAuditReceiptBoundary receipts;

    PostgresPushRowEvaluationAuditOutboxWriter(
            PushRowEvaluationAuditPort audit,
            PushQualityAuditReceiptBoundary receipts
    ) {
        this.audit = Objects.requireNonNull(audit, "audit");
        this.receipts = Objects.requireNonNull(receipts, "receipts");
    }

    @Override
    public Mono<Void> started(
            CreateCommand command,
            UUID rowEvaluationId,
            UUID commandId,
            int revisionNumber,
            UUID parentEvaluationId,
            String contentHash,
            RowEvaluationStatus previousStatus
    ) {
        Instant occurredAt = command.occurredAt();
        return receipts.registerInCurrentTransaction(
                        PushQualityAuditReceiptBoundary.Event
                                .ROW_EVALUATION_STARTED,
                        commandId,
                        occurredAt
                )
                .then(audit.rowEvaluationStarted(
                        new PushQualityAuditPort.RowEvaluationStarted(
                                command.projectId(),
                                command.sourceRunId(),
                                rowEvaluationId,
                                commandId,
                                occurredAt,
                                command.mode(),
                                command.semanticCachePolicy(),
                                revisionNumber,
                                parentEvaluationId,
                                attemptId(rowEvaluationId, 1),
                                contentHash,
                                command.reason(),
                                previousStatus,
                                RowEvaluationStatus.QUEUED,
                                false
                        )
                ));
    }

    @Override
    public Mono<Void> retryRequested(
            RetryCommand command,
            UUID commandId,
            int nextAttempt,
            Instant occurredAt,
            RowEvaluationStatus previousStatus
    ) {
        return receipts.registerInCurrentTransaction(
                        PushQualityAuditReceiptBoundary.Event
                                .ROW_EVALUATION_RETRY_REQUESTED,
                        commandId,
                        occurredAt
                )
                .then(audit.rowEvaluationRetryRequested(
                        new PushQualityAuditPort
                                .RowEvaluationRetryRequested(
                                command.projectId(),
                                command.sourceRunId(),
                                command.rowEvaluationId(),
                                commandId,
                                occurredAt,
                                CommandType.TECHNICAL_RETRY,
                                nextAttempt,
                                attemptId(
                                        command.rowEvaluationId(),
                                        nextAttempt
                                ),
                                previousStatus,
                                RowEvaluationStatus.QUEUED,
                                false
                        )
                ));
    }

    @Override
    public Mono<Void> completed(
            ClaimedJob job,
            Completion completion,
            String humanInitiatorId,
            EvaluationMode previousMode,
            RowEvaluationStatus previousStatus
    ) {
        var evaluation = completion.evaluation();
        UUID attemptId = attemptId(job);
        return receipts.registerInCurrentTransaction(
                        PushQualityAuditReceiptBoundary.Event
                                .ROW_EVALUATION_COMPLETED,
                        attemptId,
                        completion.completedAt()
                )
                .then(audit.rowEvaluationCompleted(
                        new PushQualityAuditPort.RowEvaluationCompleted(
                                job.projectId(),
                                job.resource().sourceRunId(),
                                job.resource().rowEvaluationId(),
                                attemptId,
                                completion.completedAt(),
                                new PushQualityAuditPort.RowEvaluationWorker(
                                        humanInitiatorId
                                ),
                                previousMode,
                                job.resource().revisionNumber(),
                                job.attemptNumber(),
                                previousStatus,
                                RowEvaluationStatus.COMPLETED,
                                job.resource().semanticCachePolicy(),
                                completion.cacheStatus(),
                                job.contentHash(),
                                evaluation.evaluationFingerprint(),
                                completion.semantic().state(),
                                evaluation.decision().verdict(),
                                evaluation.decision().softScore().total(),
                                evaluation.decision().requiresHumanReview()
                                        || completion.semantic()
                                        .reviewRequired(),
                                false
                        )
                ));
    }

    @Override
    public Mono<Void> failed(
            ClaimedJob job,
            String failureCode,
            Instant failedAt,
            String humanInitiatorId,
            EvaluationMode previousMode,
            RowEvaluationStatus previousStatus
    ) {
        UUID attemptId = attemptId(job);
        return receipts.registerInCurrentTransaction(
                        PushQualityAuditReceiptBoundary.Event
                                .ROW_EVALUATION_FAILED,
                        attemptId,
                        failedAt
                )
                .then(audit.rowEvaluationFailed(
                        new PushQualityAuditPort.RowEvaluationFailed(
                                job.projectId(),
                                job.resource().sourceRunId(),
                                job.resource().rowEvaluationId(),
                                attemptId,
                                failedAt,
                                new PushQualityAuditPort.RowEvaluationWorker(
                                        humanInitiatorId
                                ),
                                previousMode,
                                job.resource().revisionNumber(),
                                job.attemptNumber(),
                                previousStatus,
                                RowEvaluationStatus.FAILED,
                                job.resource().semanticCachePolicy(),
                                job.resource().cacheStatus(),
                                job.contentHash(),
                                failureCode,
                                false
                        )
                ));
    }

    private static UUID attemptId(ClaimedJob job) {
        return attemptId(
                job.resource().rowEvaluationId(),
                job.attemptNumber()
        );
    }

    private static UUID attemptId(
            UUID rowEvaluationId,
            int attemptNumber
    ) {
        return PushStableIds.forFact(
                rowEvaluationId,
                "attempt",
                Integer.toString(attemptNumber)
        );
    }
}
