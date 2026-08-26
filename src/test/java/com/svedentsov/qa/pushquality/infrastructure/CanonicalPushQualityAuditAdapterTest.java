package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.audit.application.AuditOutboxWriter;
import com.svedentsov.qa.audit.application.AuditTrustedContextResolver;
import com.svedentsov.qa.audit.domain.AuditActorType;
import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.AuditOutcome;
import com.svedentsov.qa.audit.domain.AuditProvenance;
import com.svedentsov.qa.audit.domain.AuditScopeType;
import com.svedentsov.qa.audit.domain.TrustedAuditContext;
import com.svedentsov.qa.pushquality.application.PushQualityAuditPort;
import com.svedentsov.qa.pushquality.application.PushQualityAuditPort.EvaluationStarted;
import com.svedentsov.qa.pushquality.application.PushQualityAuditPort.ExportCompletionActor;
import com.svedentsov.qa.pushquality.application.PushQualityAuditPort.ExportCompleted;
import com.svedentsov.qa.pushquality.application.PushQualityAuditPort.ExportRequested;
import com.svedentsov.qa.pushquality.application.PushQualityAuditPort.HumanRequest;
import com.svedentsov.qa.pushquality.application.PushQualityAuditPort.PreflightCompleted;
import com.svedentsov.qa.pushquality.application.PushQualityAuditPort.PreflightFailed;
import com.svedentsov.qa.pushquality.application.PushQualityAuditPort.RowEvaluationCompleted;
import com.svedentsov.qa.pushquality.application.PushQualityAuditPort.RowEvaluationCancelled;
import com.svedentsov.qa.pushquality.application.PushQualityAuditPort.RowEvaluationFailed;
import com.svedentsov.qa.pushquality.application.PushQualityAuditPort.RowEvaluationRetryRequested;
import com.svedentsov.qa.pushquality.application.PushQualityAuditPort.RowEvaluationStarted;
import com.svedentsov.qa.pushquality.application.PushQualityAuditPort.RowEvaluationWorker;
import com.svedentsov.qa.pushquality.application.PushQualityAuditPort.UploadCompleted;
import com.svedentsov.qa.pushquality.application.PushQualityAuditPort.Worker;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.Verdict;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.PreflightStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunType;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RowEvaluationStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SemanticState;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportType;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.CacheStatus;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.SemanticCachePolicy;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.CommandType;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.EvaluationMode;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;

import java.lang.reflect.RecordComponent;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CanonicalPushQualityAuditAdapterTest {

    private static final Instant OCCURRED_AT =
            Instant.parse("2026-07-28T06:15:30Z");
    private static final String RAW_SENTINEL =
            "RAW_RECIPIENT_PUSH_TEXT_SENTINEL_7F3A";

    @Test
    void requestEventsUseExactAllowlistedMappings() {
        AuditOutboxWriter outbox = mock(AuditOutboxWriter.class);
        when(outbox.enqueue(any(), any())).thenReturn(Mono.empty());
        SecurityContextAccessor security = new SecurityContextAccessor("");
        CanonicalPushQualityAuditAdapter adapter = adapter(
                outbox,
                security
        );
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID exportId = UUID.randomUUID();
        UUID approvalId = UUID.randomUUID();
        UUID rowEvaluationId = UUID.randomUUID();
        UUID parentRowEvaluationId = UUID.randomUUID();
        UUID commandId = UUID.randomUUID();
        UUID retryCommandId = UUID.randomUUID();
        UUID cancelCommandId = UUID.randomUUID();
        UUID firstAttemptId = UUID.randomUUID();
        UUID retryAttemptId = UUID.randomUUID();
        RequestIdentity human = RequestIdentity.authenticated(
                RAW_SENTINEL,
                "human-17",
                List.of("USER"),
                List.of("PUSH_QUALITY_RUN"),
                List.of(projectId.toString()),
                List.of()
        );

        Mono<Void> operations = adapter.uploadCompleted(new UploadCompleted(
                        projectId,
                        runId,
                        OCCURRED_AT,
                        hash('a'),
                        4_096
                ))
                .then(adapter.preflightCompleted(new PreflightCompleted(
                        projectId,
                        runId,
                        OCCURRED_AT.plusSeconds(1),
                        PreflightStatus.READY,
                        true,
                        73,
                        5
                )))
                .then(adapter.preflightFailed(new PreflightFailed(
                        projectId,
                        runId,
                        OCCURRED_AT.plusSeconds(2),
                        "CSV_ENCODING"
                )))
                .then(adapter.evaluationStarted(new EvaluationStarted(
                        projectId,
                        runId,
                        OCCURRED_AT.plusSeconds(3),
                        RunType.INITIAL,
                        9,
                        hash('b'),
                        hash('c'),
                        approvalId
                )))
                .then(adapter.rowEvaluationStarted(
                        new RowEvaluationStarted(
                                projectId,
                                runId,
                                rowEvaluationId,
                                commandId,
                                OCCURRED_AT.plusSeconds(4),
                                EvaluationMode.SAME_CONTENT,
                                SemanticCachePolicy.BYPASS,
                                2,
                                parentRowEvaluationId,
                                firstAttemptId,
                                hash('1'),
                                "USER_REASON_SHA256:" + hash('2'),
                                RowEvaluationStatus.COMPLETED,
                                RowEvaluationStatus.QUEUED,
                                false
                        )
                ))
                .then(adapter.rowEvaluationRetryRequested(
                        new RowEvaluationRetryRequested(
                                projectId,
                                runId,
                                rowEvaluationId,
                                retryCommandId,
                                OCCURRED_AT.plusSeconds(5),
                                CommandType.TECHNICAL_RETRY,
                                2,
                                retryAttemptId,
                                RowEvaluationStatus.FAILED,
                                RowEvaluationStatus.QUEUED,
                                false
                        )
                ))
                .then(adapter.rowEvaluationCancelled(
                        new RowEvaluationCancelled(
                                projectId,
                                runId,
                                rowEvaluationId,
                                cancelCommandId,
                                OCCURRED_AT.plusSeconds(6),
                                2,
                                RowEvaluationStatus.EVALUATING,
                                RowEvaluationStatus.CANCELLED,
                                false
                        )
                ))
                .then(adapter.exportRequested(new ExportRequested(
                        projectId,
                        runId,
                        exportId,
                        OCCURRED_AT.plusSeconds(7),
                        ExportType.CORRECTED_CSV,
                        12,
                        hash('d'),
                        "CURRENT_RUN_PROJECTION",
                        "ALL_ROWS"
                )));

        security.runAs(human, operations).block();

        List<AuditEventDraft> drafts = capturedDrafts(outbox, 8);
        List<TrustedAuditContext> contexts = capturedContexts(outbox, 8);

        assertDraft(
                drafts.get(0),
                "pushquality.upload.completed",
                AuditOutcome.SUCCESS,
                null,
                "PUSH_EVALUATION_RUN",
                runId,
                CanonicalPushQualityAuditAdapter.RUN_RECORD_TYPE,
                runId + ":UPLOAD_COMPLETED",
                Map.of(
                        "evaluationStarted", false,
                        "sourceSha256", hash('a'),
                        "sourceBytes", 4_096L
                )
        );
        assertDraft(
                drafts.get(1),
                "pushquality.preflight.completed",
                AuditOutcome.SUCCESS,
                null,
                "PUSH_EVALUATION_RUN",
                runId,
                CanonicalPushQualityAuditAdapter.RUN_RECORD_TYPE,
                runId + ":PREFLIGHT_COMPLETED",
                Map.of(
                        "preflightStatus", "READY",
                        "startAllowed", true,
                        "rowCount", 73,
                        "columnCount", 5,
                        "evaluationStarted", false
                )
        );
        assertDraft(
                drafts.get(2),
                "pushquality.preflight.failed",
                AuditOutcome.FAILURE,
                "CSV_ENCODING",
                "PUSH_EVALUATION_RUN",
                runId,
                CanonicalPushQualityAuditAdapter.RUN_RECORD_TYPE,
                runId + ":PREFLIGHT_FAILED",
                Map.of(
                        "failureCode", "CSV_ENCODING",
                        "draftCreated", false,
                        "evaluationStarted", false
                )
        );
        assertDraft(
                drafts.get(3),
                "pushquality.evaluation.started",
                AuditOutcome.SUCCESS,
                null,
                "PUSH_EVALUATION_RUN",
                runId,
                CanonicalPushQualityAuditAdapter.RUN_RECORD_TYPE,
                runId + ":EVALUATION_STARTED",
                Map.of(
                        "evaluationStarted", true,
                        "runType", "INITIAL",
                        "profileVersion", 9,
                        "configFingerprint", hash('b'),
                        "inputSnapshotHash", hash('c'),
                        "approvalId", approvalId.toString()
                )
        );
        assertDraft(
                drafts.get(4),
                "pushquality.row_evaluation.started",
                AuditOutcome.SUCCESS,
                null,
                "PUSH_ROW_EVALUATION",
                rowEvaluationId,
                CanonicalPushQualityAuditAdapter.ROW_COMMAND_RECORD_TYPE,
                commandId + ":ROW_EVALUATION_STARTED",
                Map.of(
                        "evaluationMode", "SAME_CONTENT",
                        "semanticCachePolicy", "BYPASS",
                        "revisionNumber", 2,
                        "parentRowEvaluationId",
                        parentRowEvaluationId.toString(),
                        "attemptId", firstAttemptId.toString(),
                        "contentHash", hash('1'),
                        "reasonReference",
                        "USER_REASON_SHA256:" + hash('2'),
                        "previousStatus", "COMPLETED",
                        "newStatus", "QUEUED",
                        "contributesToBatchVerdict", false
                )
        );
        assertDraft(
                drafts.get(5),
                "pushquality.row_evaluation.retry_requested",
                AuditOutcome.SUCCESS,
                null,
                "PUSH_ROW_EVALUATION",
                rowEvaluationId,
                CanonicalPushQualityAuditAdapter.ROW_COMMAND_RECORD_TYPE,
                retryCommandId
                        + ":ROW_EVALUATION_RETRY_REQUESTED",
                Map.of(
                        "retryType", "TECHNICAL_RETRY",
                        "attemptNumber", 2,
                        "attemptId", retryAttemptId.toString(),
                        "previousStatus", "FAILED",
                        "newStatus", "QUEUED",
                        "contributesToBatchVerdict", false
                )
        );
        assertDraft(
                drafts.get(6),
                "pushquality.row_evaluation.cancelled",
                AuditOutcome.SUCCESS,
                null,
                "PUSH_ROW_EVALUATION",
                rowEvaluationId,
                CanonicalPushQualityAuditAdapter.ROW_COMMAND_RECORD_TYPE,
                cancelCommandId + ":ROW_EVALUATION_CANCELLED",
                Map.of(
                        "attemptNumber", 2,
                        "previousStatus", "EVALUATING",
                        "newStatus", "CANCELLED",
                        "contributesToBatchVerdict", false
                )
        );
        assertDraft(
                drafts.get(7),
                "pushquality.export.requested",
                AuditOutcome.SUCCESS,
                null,
                "PUSH_EVALUATION_EXPORT",
                exportId,
                CanonicalPushQualityAuditAdapter.EXPORT_RECORD_TYPE,
                exportId + ":EXPORT_REQUESTED",
                Map.of(
                        "exportType", "CORRECTED_CSV",
                        "selectionCount", 12,
                        "selectionFingerprint", hash('d'),
                        "snapshotIdentity", "CURRENT_RUN_PROJECTION",
                        "filterIdentity", "ALL_ROWS"
                )
        );

        assertThat(contexts)
                .allSatisfy(context -> {
                    assertThat(context.actor().type())
                            .isEqualTo(AuditActorType.HUMAN);
                    assertThat(context.actor().id()).isEqualTo("human-17");
                    assertThat(context.scope().type())
                            .isEqualTo(AuditScopeType.PROJECT);
                    assertThat(context.scope().projectId())
                            .isEqualTo(projectId);
                    assertThat(context.correlation().runId())
                            .isEqualTo(runId);
                });
        assertThat(drafts.toString()).doesNotContain(RAW_SENTINEL);
        assertNoForbiddenPayloadKeys(drafts);
    }

    @Test
    void workerCompletionUsesSystemActorAndPersistedHumanInitiator() {
        AuditOutboxWriter outbox = mock(AuditOutboxWriter.class);
        when(outbox.enqueue(any(), any())).thenReturn(Mono.empty());
        CanonicalPushQualityAuditAdapter adapter = adapter(
                outbox,
                new SecurityContextAccessor("")
        );
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID exportId = UUID.randomUUID();

        adapter.exportCompleted(new ExportCompleted(
                projectId,
                runId,
                exportId,
                OCCURRED_AT,
                new Worker("auth0|user-42"),
                ExportType.CORRECTED_CSV,
                hash('e'),
                19,
                "push-export-manifest-v1",
                "push-corrected-csv-v1",
                "push-spreadsheet-escape-v1"
        )).block();

        AuditEventDraft draft = capturedDrafts(outbox, 1).getFirst();
        TrustedAuditContext context = capturedContexts(outbox, 1).getFirst();
        assertDraft(
                draft,
                "pushquality.export.completed",
                AuditOutcome.SUCCESS,
                null,
                "PUSH_EVALUATION_EXPORT",
                exportId,
                CanonicalPushQualityAuditAdapter.EXPORT_RECORD_TYPE,
                exportId + ":EXPORT_COMPLETED",
                Map.of(
                        "exportType", "CORRECTED_CSV",
                        "reportFingerprint", hash('e'),
                        "rowCount", 19,
                        "manifestSchemaVersion", "push-export-manifest-v1",
                        "csvSchemaVersion", "push-corrected-csv-v1",
                        "formulaEscapeVersion",
                        "push-spreadsheet-escape-v1"
                )
        );
        assertThat(context.actor().type()).isEqualTo(AuditActorType.SYSTEM);
        assertThat(new Worker("auth0|user-42").actor())
                .isEqualTo(ExportCompletionActor.WORKER);
        assertThat(context.actor().id())
                .isEqualTo(CanonicalPushQualityAuditAdapter.EXPORT_WORKER_ID);
        assertThat(context.initiator().type()).isEqualTo(AuditActorType.HUMAN);
        assertThat(context.initiator().id()).isEqualTo("auth0|user-42");
        assertThat(context.scope().type()).isEqualTo(AuditScopeType.PROJECT);
        assertThat(context.scope().projectId()).isEqualTo(projectId);
        assertThat(context.correlation().runId()).isEqualTo(runId);
        assertThat(draft.metadata())
                .doesNotContainKeys(
                        "filename",
                        "idempotencyKey",
                        "downloadToken",
                        "artifactLocator",
                        "artifactSha256",
                        "artifactBytes",
                        "requestedBy"
                );
    }

    @Test
    void rowAttemptTerminalEventsUseWorkerActorAndExactAllowlist() {
        AuditOutboxWriter outbox = mock(AuditOutboxWriter.class);
        when(outbox.enqueue(any(), any())).thenReturn(Mono.empty());
        CanonicalPushQualityAuditAdapter adapter = adapter(
                outbox,
                new SecurityContextAccessor("")
        );
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID completedEvaluationId = UUID.randomUUID();
        UUID completedAttemptId = UUID.randomUUID();
        UUID failedEvaluationId = UUID.randomUUID();
        UUID failedAttemptId = UUID.randomUUID();
        RowEvaluationWorker worker =
                new RowEvaluationWorker("auth0|row-owner-7");

        adapter.rowEvaluationCompleted(new RowEvaluationCompleted(
                        projectId,
                        runId,
                        completedEvaluationId,
                        completedAttemptId,
                        OCCURRED_AT,
                        worker,
                        EvaluationMode.EDITED_CONTENT,
                        3,
                        2,
                        RowEvaluationStatus.EVALUATING,
                        RowEvaluationStatus.COMPLETED,
                        SemanticCachePolicy.BYPASS,
                        CacheStatus.BYPASSED,
                        hash('3'),
                        hash('4'),
                        SemanticState.NOT_REQUESTED,
                        Verdict.WARN,
                        new BigDecimal("87.50"),
                        true,
                        false
                ))
                .then(adapter.rowEvaluationFailed(
                        new RowEvaluationFailed(
                                projectId,
                                runId,
                                failedEvaluationId,
                                failedAttemptId,
                                OCCURRED_AT.plusSeconds(1),
                                worker,
                                EvaluationMode.SAME_CONTENT,
                                4,
                                1,
                                RowEvaluationStatus.EVALUATING,
                                RowEvaluationStatus.FAILED,
                                SemanticCachePolicy.ALLOW_REUSE,
                                CacheStatus.MISS,
                                hash('5'),
                                "SEMANTIC_TIMEOUT",
                                false
                        )
                ))
                .block();

        List<AuditEventDraft> drafts = capturedDrafts(outbox, 2);
        List<TrustedAuditContext> contexts = capturedContexts(outbox, 2);
        assertDraft(
                drafts.get(0),
                "pushquality.row_evaluation.completed",
                AuditOutcome.SUCCESS,
                null,
                "PUSH_ROW_EVALUATION",
                completedEvaluationId,
                CanonicalPushQualityAuditAdapter.ROW_ATTEMPT_RECORD_TYPE,
                completedAttemptId + ":ROW_EVALUATION_COMPLETED",
                Map.ofEntries(
                        Map.entry("evaluationMode", "EDITED_CONTENT"),
                        Map.entry("revisionNumber", 3),
                        Map.entry("attemptNumber", 2),
                        Map.entry("previousStatus", "EVALUATING"),
                        Map.entry("newStatus", "COMPLETED"),
                        Map.entry("semanticCachePolicy", "BYPASS"),
                        Map.entry("cacheStatus", "BYPASSED"),
                        Map.entry("contentHash", hash('3')),
                        Map.entry("evaluationFingerprint", hash('4')),
                        Map.entry("semanticState", "NOT_REQUESTED"),
                        Map.entry("systemVerdict", "WARN"),
                        Map.entry(
                                "qualityScore",
                                new BigDecimal("87.50")
                        ),
                        Map.entry("requiresHumanReview", true),
                        Map.entry(
                                "contributesToBatchVerdict",
                                false
                        )
                )
        );
        assertDraft(
                drafts.get(1),
                "pushquality.row_evaluation.failed",
                AuditOutcome.FAILURE,
                "SEMANTIC_TIMEOUT",
                "PUSH_ROW_EVALUATION",
                failedEvaluationId,
                CanonicalPushQualityAuditAdapter.ROW_ATTEMPT_RECORD_TYPE,
                failedAttemptId + ":ROW_EVALUATION_FAILED",
                Map.of(
                        "evaluationMode", "SAME_CONTENT",
                        "revisionNumber", 4,
                        "attemptNumber", 1,
                        "previousStatus", "EVALUATING",
                        "newStatus", "FAILED",
                        "semanticCachePolicy", "ALLOW_REUSE",
                        "cacheStatus", "MISS",
                        "contentHash", hash('5'),
                        "failureCode", "SEMANTIC_TIMEOUT",
                        "contributesToBatchVerdict", false
                )
        );
        assertThat(contexts).allSatisfy(context -> {
            assertThat(context.actor().type())
                    .isEqualTo(AuditActorType.SYSTEM);
            assertThat(context.actor().id()).isEqualTo(
                    CanonicalPushQualityAuditAdapter
                            .ROW_EVALUATION_WORKER_ID
            );
            assertThat(context.initiator().type())
                    .isEqualTo(AuditActorType.HUMAN);
            assertThat(context.initiator().id())
                    .isEqualTo("auth0|row-owner-7");
            assertThat(context.scope().projectId()).isEqualTo(projectId);
            assertThat(context.correlation().runId()).isEqualTo(runId);
        });
        assertNoForbiddenPayloadKeys(drafts);
    }

    @Test
    void requestCompletionUsesTrustedHumanActorWithoutSyntheticInitiator() {
        AuditOutboxWriter outbox = mock(AuditOutboxWriter.class);
        when(outbox.enqueue(any(), any())).thenReturn(Mono.empty());
        SecurityContextAccessor security = new SecurityContextAccessor("");
        CanonicalPushQualityAuditAdapter adapter = adapter(
                outbox,
                security
        );
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID exportId = UUID.randomUUID();
        RequestIdentity human = RequestIdentity.authenticated(
                "export-operator",
                "human-84",
                List.of("USER"),
                List.of("PUSH_QUALITY_EXPORT"),
                List.of(projectId.toString()),
                List.of()
        );

        security.runAs(human, adapter.exportCompleted(new ExportCompleted(
                projectId,
                runId,
                exportId,
                OCCURRED_AT,
                new HumanRequest(),
                ExportType.ANNOTATED_CSV,
                hash('0'),
                31,
                "push-export-manifest-v1",
                "push-annotated-csv-v1",
                "push-spreadsheet-escape-v1"
        ))).block();

        AuditEventDraft draft = capturedDrafts(outbox, 1).getFirst();
        TrustedAuditContext context = capturedContexts(outbox, 1).getFirst();
        assertDraft(
                draft,
                "pushquality.export.completed",
                AuditOutcome.SUCCESS,
                null,
                "PUSH_EVALUATION_EXPORT",
                exportId,
                CanonicalPushQualityAuditAdapter.EXPORT_RECORD_TYPE,
                exportId + ":EXPORT_COMPLETED",
                Map.of(
                        "exportType", "ANNOTATED_CSV",
                        "reportFingerprint", hash('0'),
                        "rowCount", 31,
                        "manifestSchemaVersion", "push-export-manifest-v1",
                        "csvSchemaVersion", "push-annotated-csv-v1",
                        "formulaEscapeVersion",
                        "push-spreadsheet-escape-v1"
                )
        );
        assertThat(context.actor().type()).isEqualTo(AuditActorType.HUMAN);
        assertThat(new HumanRequest().actor())
                .isEqualTo(ExportCompletionActor.HUMAN_REQUEST);
        assertThat(context.actor().id()).isEqualTo("human-84");
        assertThat(context.initiator()).isEqualTo(context.actor());
        assertThat(context.scope().projectId()).isEqualTo(projectId);
        assertThat(context.correlation().runId()).isEqualTo(runId);
    }

    @Test
    void directServiceIdentityIsNeverMisattributedAsHuman() {
        AuditOutboxWriter outbox = mock(AuditOutboxWriter.class);
        when(outbox.enqueue(any(), any())).thenReturn(Mono.empty());
        SecurityContextAccessor security = new SecurityContextAccessor("");
        CanonicalPushQualityAuditAdapter adapter = adapter(
                outbox,
                security
        );
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        RequestIdentity service = RequestIdentity.serverFixed(
                "pushquality-automation",
                "pushquality-automation",
                List.of("ROLE_ADMIN"),
                List.of(),
                List.of(projectId.toString()),
                List.of()
        );

        security.runAs(service, adapter.uploadCompleted(new UploadCompleted(
                projectId,
                runId,
                OCCURRED_AT,
                hash('7'),
                512
        ))).block();

        TrustedAuditContext context = capturedContexts(outbox, 1).getFirst();
        assertThat(context.actor().type()).isEqualTo(AuditActorType.SERVICE);
        assertThat(context.actor().id()).isEqualTo("pushquality-automation");
        assertThat(context.initiator()).isNull();
    }

    @Test
    void typedCommandsExposeNoRawSensitiveInputSlots() {
        List<String> componentNames = Stream.of(
                        UploadCompleted.class,
                        PreflightCompleted.class,
                        PreflightFailed.class,
                        EvaluationStarted.class,
                        RowEvaluationStarted.class,
                        RowEvaluationRetryRequested.class,
                        RowEvaluationCancelled.class,
                        RowEvaluationCompleted.class,
                        RowEvaluationFailed.class,
                        ExportRequested.class,
                        ExportCompleted.class
                )
                .flatMap(type -> Arrays.stream(type.getRecordComponents()))
                .map(RecordComponent::getName)
                .map(String::toLowerCase)
                .toList();

        assertThat(componentNames)
                .noneMatch(name -> name.contains("filename"))
                .noneMatch(name -> name.contains("idempotency"))
                .noneMatch(name -> name.contains("token"))
                .noneMatch(name -> name.contains("locator"))
                .noneMatch(name -> name.contains("recipient"))
                .noneMatch(name -> name.equals("title"))
                .noneMatch(name -> name.contains("description"))
                .noneMatch(name -> name.contains("pushtext"))
                .noneMatch(name -> name.contains("exception"))
                .noneMatch(name -> name.contains("artifact"));
    }

    private CanonicalPushQualityAuditAdapter adapter(
            AuditOutboxWriter outbox,
            SecurityContextAccessor security
    ) {
        return new CanonicalPushQualityAuditAdapter(
                outbox,
                new AuditTrustedContextResolver(security)
        );
    }

    private List<AuditEventDraft> capturedDrafts(
            AuditOutboxWriter outbox,
            int count
    ) {
        ArgumentCaptor<AuditEventDraft> drafts =
                ArgumentCaptor.forClass(AuditEventDraft.class);
        verify(outbox, times(count)).enqueue(drafts.capture(), any());
        return drafts.getAllValues();
    }

    private List<TrustedAuditContext> capturedContexts(
            AuditOutboxWriter outbox,
            int count
    ) {
        ArgumentCaptor<TrustedAuditContext> contexts =
                ArgumentCaptor.forClass(TrustedAuditContext.class);
        verify(outbox, times(count)).enqueue(any(), contexts.capture());
        return contexts.getAllValues();
    }

    private void assertDraft(
            AuditEventDraft draft,
            String eventType,
            AuditOutcome outcome,
            String reasonCode,
            String targetType,
            UUID targetId,
            String recordType,
            String recordId,
            Map<String, Object> metadata
    ) {
        assertThat(draft.eventType()).isEqualTo(eventType);
        assertThat(draft.schemaVersion()).isEqualTo((short) 1);
        assertThat(draft.outcome()).isEqualTo(outcome);
        assertThat(draft.reasonCode()).isEqualTo(reasonCode);
        assertThat(draft.diagnosticRef()).isNull();
        assertThat(draft.target().type()).isEqualTo(targetType);
        assertThat(draft.target().id()).isEqualTo(targetId.toString());
        assertThat(draft.target().displaySnapshot()).isNull();
        assertThat(draft.source().system())
                .isEqualTo(CanonicalPushQualityAuditAdapter.SOURCE_SYSTEM);
        assertThat(draft.source().recordType()).isEqualTo(recordType);
        assertThat(draft.source().recordId()).isEqualTo(recordId);
        assertThat(draft.source().sequence())
                .isEqualTo(CanonicalPushQualityAuditAdapter.SOURCE_SEQUENCE);
        assertThat(draft.source().provenance())
                .isEqualTo(AuditProvenance.NATIVE);
        assertThat(draft.changes()).isEqualTo(List.of());
        assertThat(draft.metadata()).containsExactlyInAnyOrderEntriesOf(
                metadata
        );
    }

    private void assertNoForbiddenPayloadKeys(List<AuditEventDraft> drafts) {
        assertThat(drafts)
                .allSatisfy(draft -> assertThat(draft.metadata())
                        .doesNotContainKeys(
                                "filename",
                                "idempotencyKey",
                                "token",
                                "downloadToken",
                                "artifactLocator",
                                "rawRecipient",
                                "recipientId",
                                "title",
                                "description",
                                "pushText",
                                "exception",
                                "message"
                        ));
    }

    private static String hash(char value) {
        return String.valueOf(value).repeat(64);
    }
}
