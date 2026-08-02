package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.audit.application.AuditOutboxWriter;
import com.svedentsov.qa.audit.application.AuditTrustedContextResolver;
import com.svedentsov.qa.audit.domain.AuditActorType;
import com.svedentsov.qa.audit.domain.AuditCorrelation;
import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.AuditOutcome;
import com.svedentsov.qa.audit.domain.AuditPrincipal;
import com.svedentsov.qa.audit.domain.AuditProvenance;
import com.svedentsov.qa.audit.domain.AuditResourceScope;
import com.svedentsov.qa.audit.domain.AuditScopeType;
import com.svedentsov.qa.audit.domain.AuditSource;
import com.svedentsov.qa.audit.domain.AuditTarget;
import com.svedentsov.qa.audit.domain.TrustedAuditContext;
import com.svedentsov.qa.pushquality.application.PushQualityAuditPort;
import com.svedentsov.qa.pushquality.application.PushQualityAuditPort.HumanRequest;
import com.svedentsov.qa.pushquality.application.PushQualityAuditPort.Worker;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
public final class CanonicalPushQualityAuditAdapter
        implements PushQualityAuditPort {

    static final String SOURCE_SYSTEM = "pushquality";
    static final String RUN_RECORD_TYPE =
            "push_evaluation_lifecycle_event";
    static final String EXPORT_RECORD_TYPE =
            "push_export_lifecycle_event";
    static final String ROW_COMMAND_RECORD_TYPE =
            "push_row_evaluation_command";
    static final String ROW_ATTEMPT_RECORD_TYPE =
            "push_row_evaluation_attempt";
    static final long SOURCE_SEQUENCE = 0L;
    static final String EXPORT_WORKER_ID = "pushquality-export-worker";
    static final String ROW_EVALUATION_WORKER_ID =
            "pushquality-row-evaluation-worker";

    private static final String UPLOAD_COMPLETED =
            "pushquality.upload.completed";
    private static final String PREFLIGHT_COMPLETED =
            "pushquality.preflight.completed";
    private static final String PREFLIGHT_FAILED =
            "pushquality.preflight.failed";
    private static final String EVALUATION_STARTED =
            "pushquality.evaluation.started";
    private static final String ROW_EVALUATION_STARTED =
            "pushquality.row_evaluation.started";
    private static final String ROW_EVALUATION_RETRY_REQUESTED =
            "pushquality.row_evaluation.retry_requested";
    private static final String ROW_EVALUATION_COMPLETED =
            "pushquality.row_evaluation.completed";
    private static final String ROW_EVALUATION_FAILED =
            "pushquality.row_evaluation.failed";
    private static final String EXPORT_REQUESTED =
            "pushquality.export.requested";
    private static final String EXPORT_COMPLETED =
            "pushquality.export.completed";

    private final AuditOutboxWriter outboxWriter;
    private final AuditTrustedContextResolver contextResolver;
    private final TransactionalOperator transactions;

    @Autowired
    public CanonicalPushQualityAuditAdapter(
            AuditOutboxWriter outboxWriter,
            AuditTrustedContextResolver contextResolver,
            ReactiveTransactionManager transactionManager
    ) {
        this(
                outboxWriter,
                contextResolver,
                TransactionalOperator.create(transactionManager)
        );
    }

    CanonicalPushQualityAuditAdapter(
            AuditOutboxWriter outboxWriter,
            AuditTrustedContextResolver contextResolver
    ) {
        this(
                outboxWriter,
                contextResolver,
                (TransactionalOperator) null
        );
    }

    private CanonicalPushQualityAuditAdapter(
            AuditOutboxWriter outboxWriter,
            AuditTrustedContextResolver contextResolver,
            TransactionalOperator transactions
    ) {
        this.outboxWriter = outboxWriter;
        this.contextResolver = contextResolver;
        this.transactions = transactions;
    }

    @Override
    public Mono<Void> uploadCompleted(UploadCompleted command) {
        return Mono.defer(() -> requestEvent(
                command.projectId(),
                command.runId(),
                command.runId(),
                command.occurredAt(),
                UPLOAD_COMPLETED,
                RUN_RECORD_TYPE,
                sourceId(command.runId(), "UPLOAD_COMPLETED"),
                AuditOutcome.SUCCESS,
                null,
                "PUSH_EVALUATION_RUN",
                Map.of(
                        "evaluationStarted", false,
                        "sourceSha256", command.sourceSha256(),
                        "sourceBytes", command.sourceBytes()
                )
        ));
    }

    @Override
    public Mono<Void> preflightCompleted(PreflightCompleted command) {
        return Mono.defer(() -> requestEvent(
                command.projectId(),
                command.runId(),
                command.runId(),
                command.occurredAt(),
                PREFLIGHT_COMPLETED,
                RUN_RECORD_TYPE,
                sourceId(command.runId(), "PREFLIGHT_COMPLETED"),
                AuditOutcome.SUCCESS,
                null,
                "PUSH_EVALUATION_RUN",
                Map.of(
                        "preflightStatus",
                        command.preflightStatus().name(),
                        "startAllowed",
                        command.startAllowed(),
                        "rowCount",
                        command.rowCount(),
                        "columnCount",
                        command.columnCount(),
                        "evaluationStarted",
                        false
                )
        ));
    }

    @Override
    public Mono<Void> preflightFailed(PreflightFailed command) {
        return Mono.defer(() -> requestEvent(
                command.projectId(),
                command.runId(),
                command.runId(),
                command.occurredAt(),
                PREFLIGHT_FAILED,
                RUN_RECORD_TYPE,
                sourceId(command.runId(), "PREFLIGHT_FAILED"),
                AuditOutcome.FAILURE,
                command.failureCode(),
                "PUSH_EVALUATION_RUN",
                Map.of(
                        "failureCode", command.failureCode(),
                        "draftCreated", false,
                        "evaluationStarted", false
                )
        ));
    }

    @Override
    public Mono<Void> evaluationStarted(EvaluationStarted command) {
        return Mono.defer(() -> requestEvent(
                command.projectId(),
                command.runId(),
                command.runId(),
                command.occurredAt(),
                EVALUATION_STARTED,
                RUN_RECORD_TYPE,
                sourceId(command.runId(), "EVALUATION_STARTED"),
                AuditOutcome.SUCCESS,
                null,
                "PUSH_EVALUATION_RUN",
                Map.of(
                        "evaluationStarted", true,
                        "runType", command.runType().name(),
                        "profileVersion", command.profileVersion(),
                        "configFingerprint", command.configFingerprint(),
                        "inputSnapshotHash", command.inputSnapshotHash(),
                        "approvalId", command.approvalId().toString()
                )
        ));
    }

    @Override
    public Mono<Void> rowEvaluationStarted(
            RowEvaluationStarted command
    ) {
        return Mono.defer(() -> requestEvent(
                command.projectId(),
                command.runId(),
                command.rowEvaluationId(),
                command.occurredAt(),
                ROW_EVALUATION_STARTED,
                ROW_COMMAND_RECORD_TYPE,
                sourceId(
                        command.commandId(),
                        "ROW_EVALUATION_STARTED"
                ),
                AuditOutcome.SUCCESS,
                null,
                "PUSH_ROW_EVALUATION",
                Map.of(
                        "evaluationMode",
                        command.evaluationMode().name(),
                        "semanticCachePolicy",
                        command.semanticCachePolicy().name(),
                        "revisionNumber",
                        command.revisionNumber(),
                        "parentRowEvaluationId",
                        command.parentRowEvaluationId().toString(),
                        "attemptId",
                        command.attemptId().toString(),
                        "contentHash",
                        command.contentHash(),
                        "reasonReference",
                        command.reasonReference(),
                        "previousStatus",
                        command.previousStatus().name(),
                        "newStatus",
                        command.newStatus().name(),
                        "contributesToBatchVerdict",
                        command.contributesToBatchVerdict()
                )
        ));
    }

    @Override
    public Mono<Void> rowEvaluationRetryRequested(
            RowEvaluationRetryRequested command
    ) {
        return Mono.defer(() -> requestEvent(
                command.projectId(),
                command.runId(),
                command.rowEvaluationId(),
                command.occurredAt(),
                ROW_EVALUATION_RETRY_REQUESTED,
                ROW_COMMAND_RECORD_TYPE,
                sourceId(
                        command.commandId(),
                        "ROW_EVALUATION_RETRY_REQUESTED"
                ),
                AuditOutcome.SUCCESS,
                null,
                "PUSH_ROW_EVALUATION",
                Map.of(
                        "retryType", command.retryType().name(),
                        "attemptNumber", command.attemptNumber(),
                        "attemptId", command.attemptId().toString(),
                        "previousStatus",
                        command.previousStatus().name(),
                        "newStatus", command.newStatus().name(),
                        "contributesToBatchVerdict",
                        command.contributesToBatchVerdict()
                )
        ));
    }

    @Override
    public Mono<Void> rowEvaluationCompleted(
            RowEvaluationCompleted command
    ) {
        return Mono.defer(() -> workerRowEvent(
                command.projectId(),
                command.runId(),
                command.rowEvaluationId(),
                command.attemptId(),
                command.occurredAt(),
                command.completionContext(),
                ROW_EVALUATION_COMPLETED,
                AuditOutcome.SUCCESS,
                null,
                Map.ofEntries(
                        Map.entry(
                                "evaluationMode",
                                command.evaluationMode().name()
                        ),
                        Map.entry(
                                "revisionNumber",
                                command.revisionNumber()
                        ),
                        Map.entry(
                                "attemptNumber",
                                command.attemptNumber()
                        ),
                        Map.entry(
                                "previousStatus",
                                command.previousStatus().name()
                        ),
                        Map.entry(
                                "newStatus",
                                command.newStatus().name()
                        ),
                        Map.entry(
                                "semanticCachePolicy",
                                command.semanticCachePolicy().name()
                        ),
                        Map.entry(
                                "cacheStatus",
                                command.cacheStatus().name()
                        ),
                        Map.entry("contentHash", command.contentHash()),
                        Map.entry(
                                "evaluationFingerprint",
                                command.evaluationFingerprint()
                        ),
                        Map.entry(
                                "semanticState",
                                command.semanticState().name()
                        ),
                        Map.entry(
                                "systemVerdict",
                                command.systemVerdict().name()
                        ),
                        Map.entry(
                                "qualityScore",
                                command.qualityScore()
                        ),
                        Map.entry(
                                "requiresHumanReview",
                                command.requiresHumanReview()
                        ),
                        Map.entry(
                                "contributesToBatchVerdict",
                                command.contributesToBatchVerdict()
                        )
                )
        ));
    }

    @Override
    public Mono<Void> rowEvaluationFailed(
            RowEvaluationFailed command
    ) {
        return Mono.defer(() -> workerRowEvent(
                command.projectId(),
                command.runId(),
                command.rowEvaluationId(),
                command.attemptId(),
                command.occurredAt(),
                command.completionContext(),
                ROW_EVALUATION_FAILED,
                AuditOutcome.FAILURE,
                command.failureCode(),
                Map.ofEntries(
                        Map.entry(
                                "evaluationMode",
                                command.evaluationMode().name()
                        ),
                        Map.entry(
                                "revisionNumber",
                                command.revisionNumber()
                        ),
                        Map.entry(
                                "attemptNumber",
                                command.attemptNumber()
                        ),
                        Map.entry(
                                "previousStatus",
                                command.previousStatus().name()
                        ),
                        Map.entry(
                                "newStatus",
                                command.newStatus().name()
                        ),
                        Map.entry(
                                "semanticCachePolicy",
                                command.semanticCachePolicy().name()
                        ),
                        Map.entry(
                                "cacheStatus",
                                command.cacheStatus().name()
                        ),
                        Map.entry("contentHash", command.contentHash()),
                        Map.entry("failureCode", command.failureCode()),
                        Map.entry(
                                "contributesToBatchVerdict",
                                command.contributesToBatchVerdict()
                        )
                )
        ));
    }

    @Override
    public Mono<Void> exportRequested(ExportRequested command) {
        return Mono.defer(() -> requestEvent(
                command.projectId(),
                command.runId(),
                command.exportId(),
                command.occurredAt(),
                EXPORT_REQUESTED,
                EXPORT_RECORD_TYPE,
                sourceId(command.exportId(), "EXPORT_REQUESTED"),
                AuditOutcome.SUCCESS,
                null,
                "PUSH_EVALUATION_EXPORT",
                Map.of(
                        "exportType", command.exportType().name(),
                        "selectionCount", command.selectionCount(),
                        "selectionFingerprint",
                        command.selectionFingerprint(),
                        "snapshotIdentity", command.snapshotIdentity(),
                        "filterIdentity", command.filterIdentity()
                )
        ));
    }

    @Override
    public Mono<Void> exportCompleted(ExportCompleted command) {
        return Mono.defer(() -> {
            String sourceId = sourceId(
                    command.exportId(),
                    "EXPORT_COMPLETED"
            );
            AuditSource source = source(EXPORT_RECORD_TYPE, sourceId);
            AuditEventDraft draft = draft(
                    EXPORT_COMPLETED,
                    command.occurredAt(),
                    AuditOutcome.SUCCESS,
                    null,
                    "PUSH_EVALUATION_EXPORT",
                    command.exportId(),
                    source,
                    Map.of(
                            "exportType", command.exportType().name(),
                            "reportFingerprint",
                            command.reportFingerprint(),
                            "rowCount", command.rowCount(),
                            "manifestSchemaVersion",
                            command.manifestSchemaVersion(),
                            "csvSchemaVersion",
                            command.csvSchemaVersion(),
                            "formulaEscapeVersion",
                            command.formulaEscapeVersion()
                    )
            );
            if (command.completionContext() instanceof HumanRequest) {
                return inTransaction(contextResolver.currentIdentity(
                                scope(command.projectId()),
                                correlation(command.runId()),
                                null,
                                null
                        )
                        .flatMap(context -> outboxWriter.enqueue(
                                draft,
                                context
                        )));
            }
            Worker worker = (Worker) command.completionContext();
            TrustedAuditContext context = withHumanInitiator(
                    contextResolver.systemContext(
                            EXPORT_WORKER_ID,
                            scope(command.projectId()),
                            correlation(command.runId())
                    ),
                    worker.humanInitiatorId()
            );
            return inTransaction(
                    outboxWriter.enqueue(draft, context)
            );
        });
    }

    private Mono<Void> requestEvent(
            UUID projectId,
            UUID runId,
            UUID targetId,
            Instant occurredAt,
            String eventType,
            String recordType,
            String recordId,
            AuditOutcome outcome,
            String reasonCode,
            String targetType,
            Map<String, Object> metadata
    ) {
        AuditSource source = source(recordType, recordId);
        return inTransaction(contextResolver.currentIdentity(
                        scope(projectId),
                        correlation(runId),
                        null,
                        null
                )
                .flatMap(context -> outboxWriter.enqueue(
                        draft(
                                eventType,
                                occurredAt,
                                outcome,
                                reasonCode,
                                targetType,
                                targetId,
                                source,
                                metadata
                        ),
                        context
                )));
    }

    private Mono<Void> workerRowEvent(
            UUID projectId,
            UUID runId,
            UUID rowEvaluationId,
            UUID attemptId,
            Instant occurredAt,
            PushQualityAuditPort.RowEvaluationWorker completionContext,
            String eventType,
            AuditOutcome outcome,
            String reasonCode,
            Map<String, Object> metadata
    ) {
        AuditSource source = source(
                ROW_ATTEMPT_RECORD_TYPE,
                sourceId(
                        attemptId,
                        eventType.equals(ROW_EVALUATION_COMPLETED)
                                ? "ROW_EVALUATION_COMPLETED"
                                : "ROW_EVALUATION_FAILED"
                )
        );
        AuditEventDraft draft = draft(
                eventType,
                occurredAt,
                outcome,
                reasonCode,
                "PUSH_ROW_EVALUATION",
                rowEvaluationId,
                source,
                metadata
        );
        TrustedAuditContext context = withHumanInitiator(
                contextResolver.systemContext(
                        ROW_EVALUATION_WORKER_ID,
                        scope(projectId),
                        correlation(runId)
                ),
                completionContext.humanInitiatorId()
        );
        return inTransaction(outboxWriter.enqueue(draft, context));
    }

    private <T> Mono<T> inTransaction(Mono<T> work) {
        return transactions == null ? work : transactions.transactional(work);
    }

    private AuditEventDraft draft(
            String eventType,
            Instant occurredAt,
            AuditOutcome outcome,
            String reasonCode,
            String targetType,
            UUID targetId,
            AuditSource source,
            Map<String, Object> metadata
    ) {
        return new AuditEventDraft(
                eventType,
                (short) 1,
                occurredAt,
                outcome,
                reasonCode,
                null,
                new AuditTarget(targetType, targetId.toString(), null),
                source,
                List.of(),
                metadata
        );
    }

    private AuditSource source(String recordType, String recordId) {
        return new AuditSource(
                SOURCE_SYSTEM,
                recordType,
                recordId,
                SOURCE_SEQUENCE,
                AuditProvenance.NATIVE
        );
    }

    private String sourceId(UUID id, String eventLabel) {
        return id + ":" + eventLabel;
    }

    private AuditResourceScope scope(UUID projectId) {
        return new AuditResourceScope(
                AuditScopeType.PROJECT,
                projectId.toString(),
                null,
                projectId
        );
    }

    private AuditCorrelation correlation(UUID runId) {
        return new AuditCorrelation(
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                runId,
                null,
                null,
                null,
                null
        );
    }

    private TrustedAuditContext withHumanInitiator(
            TrustedAuditContext systemContext,
            String humanInitiatorId
    ) {
        return new TrustedAuditContext(
                systemContext.actor(),
                new AuditPrincipal(
                        AuditActorType.HUMAN,
                        humanInitiatorId,
                        null
                ),
                systemContext.parentActor(),
                systemContext.impersonatorUserId(),
                systemContext.authType(),
                systemContext.tokenFingerprint(),
                systemContext.remoteAddress(),
                systemContext.userAgent(),
                systemContext.scope(),
                systemContext.correlation()
        );
    }
}
