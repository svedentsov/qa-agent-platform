package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushRowEvaluationCommandPort;
import com.svedentsov.qa.pushquality.application.PushRowEvaluationWorkPort;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fast repository contract checks. PostgreSQL itself additionally enforces
 * these invariants in V482; this suite keeps the adapter's SQL orchestration
 * from silently drifting away from that database contract.
 */
class PushRowEvaluationRepositoryContractTest {

    private static final Path SOURCE = Path.of(
            "src/main/java/com/svedentsov/qa/pushquality/"
                    + "infrastructure/"
                    + "PostgresPushRowEvaluationPersistence.java"
    );
    private static final Path AUDIT_SOURCE = Path.of(
            "src/main/java/com/svedentsov/qa/pushquality/"
                    + "infrastructure/"
                    + "PostgresPushRowEvaluationAuditOutboxWriter.java"
    );
    private static final Path APPROVAL_SOURCE = Path.of(
            "src/main/java/com/svedentsov/qa/pushquality/"
                    + "infrastructure/"
                    + "PostgresPushSemanticExecutionApprovalAdapter.java"
    );
    private static final Path CONTEXT_SOURCE = Path.of(
            "src/main/java/com/svedentsov/qa/pushquality/"
                    + "infrastructure/"
                    + "PostgresPushEvaluationPersistence.java"
    );
    @Test
    void implementsTheIndividualEvaluationPort() {
        assertThat(PushRowEvaluationCommandPort.class)
                .isAssignableFrom(
                        PostgresPushRowEvaluationRepository.class
                );
        assertThat(PushRowEvaluationWorkPort.class)
                .isAssignableFrom(
                        PostgresPushRowEvaluationRepository.class
                );
    }

    @Test
    void exactReplayIsCheckedBeforeMutableAdmissionState()
            throws IOException {
        String create = method(
                source(),
                "public Mono<Resource> create(",
                "public Mono<Resource> retry("
        );

        assertThat(create)
                .contains("findCommand(")
                .contains("replayCreate(existing, command)")
                .contains("createLocked(command)");
        assertThat(create.indexOf("findCommand("))
                .isLessThan(create.indexOf("createLocked(command)"));

        String admission = method(
                source(),
                "private Mono<Resource> createLocked(",
                "private Mono<Resource> insertCreatedRevision("
        );
        assertThat(admission.indexOf("lockSourceRun("))
                .isLessThan(admission.indexOf("lockSourceRow("));
        assertThat(admission.indexOf("lockSourceRow("))
                .isLessThan(admission.indexOf(
                        "lockLatestEvaluation("
                ));
    }

    @Test
    void terminalSourceRunsAllowIndividualReevaluation()
            throws IOException {
        String creation = method(
                source(),
                "private Mono<Resource> createLocked(",
                "private Mono<Resource> insertCreatedRevision("
        );
        String validation = method(
                source(),
                "private void validateIndividualRevisionSourceRun(",
                "private void validateTechnicalRetrySourceRun("
        );

        assertThat(creation)
                .contains("validateIndividualRevisionSourceRun(");
        assertThat(validation)
                .contains(
                        "terminalSourceRun(run.status())",
                        "SOURCE_RUN_NOT_COMPLETED",
                        "validateAvailableSource(run, occurredAt)"
                );
        assertThat(source())
                .contains(
                        "\"COMPLETED\".equals(status)",
                        "\"FAILED\".equals(status)",
                        "\"CANCELLED\".equals(status)"
                );
    }

    @Test
    void technicalRetryAllowsTerminalRunsAndKeepsIndividualFailedGuards()
            throws IOException {
        String retry = method(
                source(),
                "private Mono<Resource> retryLocked(",
                "private Mono<Resource> retryFailedLocked("
        );
        String validation = method(
                source(),
                "private void validateTechnicalRetrySourceRun(",
                "private void validateAvailableSource("
        );
        String evaluationLock = method(
                source(),
                "private Mono<RetryEvaluation> lockRetryEvaluation(",
                "private Mono<LockedRow> lockCancelRow("
        );

        assertThat(retry)
                .contains(
                        "validateTechnicalRetrySourceRun(",
                        "evaluation.status()",
                        "RowEvaluationStatus.FAILED"
                );
        assertThat(validation)
                .contains(
                        "terminalSourceRun(run.status())",
                        "SOURCE_RUN_NOT_COMPLETED",
                        "validateAvailableSource(run, occurredAt)"
                );
        assertThat(evaluationLock)
                .contains("AND NOT contributes_to_batch_verdict");
        assertThat(source())
                .contains(
                        "\"COMPLETED\".equals(status)",
                        "\"FAILED\".equals(status)",
                        "\"CANCELLED\".equals(status)"
                );
    }

    @Test
    void failedRetryUsesCommandThenJobThenEvaluationOrdering()
            throws IOException {
        String retry = method(
                source(),
                "private Mono<Resource> retryFailedLocked(",
                "private Mono<UUID> lockProject("
        );

        assertThat(retry.indexOf("insertCommand("))
                .isLessThan(retry.indexOf("requeueFailedJob("));
        assertThat(retry.indexOf("requeueFailedJob("))
                .isLessThan(retry.indexOf(
                        "requeueFailedEvaluation("
                ));
        assertThat(retry)
                .contains("command.rowEvaluationId()")
                .contains("\"TECHNICAL_RETRY\"");
    }

    @Test
    void cancellationUsesCommandAndBothWorkerFencesBeforeAudit()
            throws IOException {
        String cancellation = method(
                source(),
                "private Mono<Resource> cancelLocked(\n"
                        + "        CancelCommand command,",
                "private Mono<UUID> lockProject("
        );

        assertThat(cancellation.indexOf("insertCommand("))
                .isLessThan(cancellation.indexOf("cancelJob("));
        assertThat(cancellation.indexOf("cancelJob("))
                .isLessThan(cancellation.indexOf("cancelEvaluation("));
        assertThat(cancellation.indexOf("cancelEvaluation("))
                .isLessThan(cancellation.indexOf("auditOutbox.cancelled("));
        assertThat(cancellation)
                .contains("CommandType.CANCEL")
                .contains("RowEvaluationStatus.CANCELLED")
                .contains("Math.max(job.attemptCount(), 1)");
        assertThat(source())
                .contains("status = 'CANCELLED'")
                .contains("lease_token = NULL")
                .contains("version = version + 1")
                .contains("AND NOT contributes_to_batch_verdict");
    }

    @Test
    void workerClaimsAndTerminalWritesCarryLeaseAndVersionFences()
            throws IOException {
        String source = source();

        assertThat(source)
                .contains("FOR UPDATE OF job, evaluation SKIP LOCKED")
                .contains("lease_token = :leaseToken")
                .contains("lease_expires_at > clock_timestamp()")
                .contains("version >= :claimVersion")
                .contains("version = :expectedVersion");
        assertThat(source)
                .contains("ROW_EVALUATION_LEASE_EXPIRED")
                .contains("attempt_count = :attemptNumber");
    }

    @Test
    void workerRenewalNeverShortensLeaseAndQueueSnapshotUsesDatabaseTime()
            throws IOException {
        String source = source();
        String renewal = method(
                source,
                "public Mono<Boolean> renewLease(",
                "public Mono<Boolean> complete("
        );
        String snapshot = method(
                source,
                "public Mono<com.svedentsov.qa.pushquality.application\n"
                        + "        .PushWorkerLeaseMetricsPort.QueueSnapshot> "
                        + "queueSnapshot() {",
                "private Mono<Void> insertCompletionFacts("
        );

        assertThat(renewal)
                .contains(
                        "GREATEST(",
                        "lease_expires_at",
                        "WITH db_time AS MATERIALIZED",
                        "clock_timestamp() AS renewed_at",
                        ":leaseSeconds",
                        "status = 'RUNNING'",
                        "lease_owner = :leaseOwner",
                        "lease_token = :leaseToken",
                        "lease_expires_at > db_time.renewed_at"
                );
        assertThat(snapshot)
                .contains(
                        "WITH observed AS MATERIALIZED",
                        "clock_timestamp() AS now",
                        "COUNT(eligible.ready_at) AS queue_depth",
                        "MIN(eligible.ready_at)",
                        "AND NOT evaluation.contributes_to_batch_verdict",
                        "AND run.status IN (",
                        "'COMPLETED', 'FAILED', 'CANCELLED'",
                        "PostgresPushWorkerQueueSnapshotMapper.map(row)"
                )
                .doesNotContain("run.status = 'COMPLETED'");
    }

    @Test
    void individualCompletionDoesNotOverwriteBatchProjection()
            throws IOException {
        String projection = method(
                source(),
                "private Mono<Void> advanceRouteRow(",
                "private Mono<Void> retryAttempt("
        );

        assertThat(projection)
                .contains("latest_row_evaluation_id")
                .contains("row_version = row_version + 1")
                .contains("updated_at = :occurredAt")
                .doesNotContain("initial_row_evaluation_id")
                .doesNotContain("system_verdict")
                .doesNotContain("effective_verdict")
                .doesNotContain("quality_score")
                .doesNotContain("max_severity")
                .doesNotContain("display_metrics_json")
                .doesNotContain("review_state");

        assertThat(source())
                .doesNotContain("INSERT INTO push_row_metric_results");
    }

    @Test
    void editedContentUsesParentLineageAndRootDeadline()
            throws IOException {
        String edited = method(
                source(),
                "private Mono<Void> insertEditedContent(",
                "private Mono<Void> insertApproval("
        );

        assertThat(edited)
                .contains("parent_content_revision_id")
                .contains("parent.contentRevisionId()")
                .contains("run.rootSourceExpiresAt()")
                .contains("EDITED_CONTENT_ALREADY_EXISTS");
    }

    @Test
    void contentRevisionAndEncryptedArtifactKeepSeparateIdentities()
            throws IOException {
        String claim = method(
                source(),
                "private static ClaimedJob claimedJob(",
                "private Mono<LockedFencedJob> lockFencedJob("
        );

        assertThat(claim)
                .contains("artifactCoordinate(")
                .contains("work.contentRevisionId()")
                .contains("work.encryptedArtifactLocator()")
                .doesNotContain(
                        "coordinate.artifactId().equals("
                );
        assertThat(source())
                .contains("\"pushquality://projects/\" + projectId")
                .contains("UUID.fromString(artifact)");
    }

    @Test
    void queuedRevisionDoesNotPersistRetiredImprovementData()
            throws IOException {
        String insert = method(
                source(),
                "private Mono<Void> insertQueuedEvaluation(",
                "private Mono<Void> insertCommand("
        );

        assertThat(source())
                .doesNotContain(
                        "improvement_plan_json",
                        "recommendation_policy_version",
                        "INCOMPLETE_IMPROVEMENT_PLAN",
                        "push-remediation-v1"
                );
        assertThat(insert)
                .contains(
                        "semantic_cache_policy",
                        "cache_status",
                        "command.semanticVersions().promptVersion()"
                )
                .doesNotContain("improvementPlan", "recommendationPolicy");
    }

    @Test
    void admissionFreezesCommandSemanticPinsAndCompletionKeepsThemImmutable()
            throws IOException {
        String source = source();
        String insert = method(
                source,
                "private Mono<Void> insertQueuedEvaluation(",
                "private Mono<Void> insertCommand("
        );
        String completion = method(
                source,
                "private Mono<Void> completeEvaluation(",
                "private Mono<Void> completeJob("
        );

        assertThat(insert)
                .contains(
                        "command.semanticVersions().promptVersion()",
                        "command.semanticVersions().rubricVersion()",
                        ".modelCapabilityProfileVersion()",
                        "command.semanticVersions().modelFingerprint()"
                )
                .doesNotContain(
                        "parent.promptVersion()",
                        "parent.rubricVersion()",
                        "parent.modelFingerprint()",
                        "calibration_profile_version",
                        ".calibrationProfileVersion()"
                );
        assertThat(completion)
                .contains("semantic_state = :semanticState")
                .contains("latest_semantic_execution_id")
                .doesNotContain(
                        "prompt_version =",
                        "rubric_version =",
                        "model_fingerprint =",
                        "calibration_profile_version ="
                );
    }

    @Test
    void individualCompletionPersistsOnlyEvaluationAndSemanticFacts()
            throws IOException {
        String source = source();
        String completion = method(
                source,
                "public Mono<Boolean> complete(",
                "public Mono<Boolean> scheduleRetry("
        );
        String terminalUpdate = method(
                source,
                "private Mono<Void> completeEvaluation(",
                "private Mono<Void> completeJob("
        );

        assertThat(completion.indexOf("insertCompletionFacts("))
                .isLessThan(completion.indexOf("completeEvaluation("));
        assertThat(source).doesNotContain(
                "loadCompletionImprovementPlan(",
                "improvementPlans.assembleStored(",
                "remediation_target_fields",
                "recommendation_policy_version"
        );
        assertThat(terminalUpdate)
                .contains("jsonCodec.write(")
                .contains("displayMetrics(")
                .doesNotContain("improvementPlan", "remediation");
    }

    @Test
    void semanticAuthorityIsExactAndEndsWhenRevisionIsTerminal()
            throws IOException {
        String source = Files.readString(APPROVAL_SOURCE)
                .replace("\r\n", "\n")
                .replace('\r', '\n');

        assertThat(source)
                .contains(
                        "approval.evaluation_subject_type =\n"
                                + "                               'BATCH_RUN'",
                        "'VALIDATING', 'EVALUATING',\n"
                                + "                               'AGGREGATING', 'COMPLETED'",
                        "approval.evaluation_subject_type =\n"
                                + "                               'ROW_REVISION'",
                        "'COMPLETED', 'FAILED', 'CANCELLED'",
                        "revision.approval_id =",
                        "approval.id",
                        "revision.status =",
                        "'EVALUATING'",
                        "AND NOT revision\n"
                                + "                                       .contributes_to_batch_verdict",
                        "batch.task_input_fingerprint =",
                        ":taskInputFingerprint",
                        "batch.batch_fingerprint = :batchFingerprint"
                )
                .containsOnlyOnce(
                        "'VALIDATING', 'EVALUATING',\n"
                                + "                               'AGGREGATING', 'COMPLETED'"
                )
                .containsOnlyOnce(
                        "'COMPLETED', 'FAILED', 'CANCELLED'"
                );
    }

    @Test
    void workerClaimCarriesFrozenPinsApprovalAndExactRetention()
            throws IOException {
        String source = source();
        String claimSql = method(
                source,
                "private Mono<LockedWork> lockNextWork(",
                "private Mono<LockedWork> promoteRetryWait("
        );
        String claimedJob = method(
                source,
                "private static ClaimedJob claimedJob(",
                "private Mono<LockedFencedJob> lockFencedJob("
        );

        assertThat(claimSql)
                .contains(
                        "evaluation.approval_id",
                        "evaluation.prompt_version",
                        "evaluation.rubric_version",
                        ".model_capability_profile_version",
                        "evaluation.model_fingerprint",
                        "content.retention_deadline",
                        "AND NOT evaluation.contributes_to_batch_verdict",
                        "AND run.status IN (",
                        "'COMPLETED', 'FAILED', 'CANCELLED'"
                )
                .doesNotContain(
                        "evaluation.calibration_profile_version",
                        "run.input_snapshot_json",
                        "run.status = 'COMPLETED'"
                );
        assertThat(claimedJob)
                .contains(
                        "work.approvalId()",
                        "work.promptVersion()",
                        "work.rubricVersion()",
                        "work.modelCapabilityProfileVersion()",
                        "work.modelFingerprint()",
                        "work.retentionDeadline()"
                )
                .doesNotContain("work.calibrationProfileVersion()");
    }

    @Test
    void rowProcessorContextAcceptsOnlyRetainedTerminalParentRuns()
            throws IOException {
        String contextSource = Files.readString(CONTEXT_SOURCE)
                .replace("\r\n", "\n")
                .replace('\r', '\n');
        String completed = method(
                contextSource,
                "public Mono<EvaluationContext> "
                        + "loadCompletedEvaluationContext(",
                "/**\n"
                        + "     * Loads retained immutable source context"
        );
        String terminal = method(
                contextSource,
                "private Mono<EvaluationContext> "
                        + "loadTerminalSourceEvaluationContext(",
                "public Mono<EvaluationContext> loadAggregationContext("
        );
        String loader = method(
                contextSource,
                "private Mono<EvaluationContext> "
                        + "loadEvaluationContextForStatus(",
                "public Mono<Boolean> verifyPersistedCorrection("
        );

        assertThat(completed)
                .contains("loadTerminalSourceEvaluationContext(");
        assertThat(terminal)
                .contains(
                        "\"COMPLETED\"",
                        "true,\n            true"
                );
        assertThat(loader)
                .contains(
                        ":acceptTerminalSourceStatus",
                        "'COMPLETED', 'FAILED', 'CANCELLED'",
                        "NOT :acceptTerminalSourceStatus",
                        "r.status = :requiredStatus",
                        "r.source_state = 'AVAILABLE'",
                        "r.source_expires_at",
                        "root.source_state = 'AVAILABLE'",
                        "root.source_expires_at",
                        "> clock_timestamp()"
                );
        assertThat(contextSource)
                .contains(
                        "\"EVALUATING\",\n            false,\n            false",
                        "\"AGGREGATING\",\n            true,\n            false",
                        "p.version = r.profile_version",
                        "push_evaluator_profile_publications exact_publication"
                );
    }

    @Test
    void individualLifecycleRegistersReceiptsAndCanonicalAuditInLedgerOrder()
            throws IOException {
        String source = source();
        String auditSource = Files.readString(AUDIT_SOURCE);
        String created = method(
                source,
                "private Mono<Resource> insertCreatedRevision(",
                "private Mono<Resource> retryLocked("
        );
        String retried = method(
                source,
                "private Mono<Resource> retryFailedLocked(",
                "private Mono<UUID> lockProject("
        );
        String completed = method(
                source,
                "public Mono<Boolean> complete(",
                "public Mono<Boolean> scheduleRetry("
        );
        String failed = method(
                source,
                "public Mono<Boolean> fail(",
                "public Mono<com.svedentsov.qa.pushquality.application"
        );
        String startedAudit = method(
                auditSource,
                "public Mono<Void> started(",
                "public Mono<Void> retryRequested("
        );
        String retriedAudit = method(
                auditSource,
                "public Mono<Void> retryRequested(",
                "public Mono<Void> completed("
        );
        String completedAudit = method(
                auditSource,
                "public Mono<Void> completed(",
                "public Mono<Void> failed("
        );
        String failedAudit = method(
                auditSource,
                "public Mono<Void> failed(",
                "private static UUID attemptId("
        );

        assertThat(created.indexOf("updateLatestPointer("))
                .isLessThan(created.indexOf(
                        "auditOutbox.started("
                ));
        assertThat(startedAudit.indexOf("ROW_EVALUATION_STARTED"))
                .isLessThan(startedAudit.indexOf(
                        "audit.rowEvaluationStarted("
                ));
        assertThat(retried.indexOf("updateLatestPointer("))
                .isLessThan(retried.indexOf(
                        "auditOutbox.retryRequested("
                ));
        assertThat(retriedAudit.indexOf(
                "ROW_EVALUATION_RETRY_REQUESTED"
        )).isLessThan(retriedAudit.indexOf(
                "audit.rowEvaluationRetryRequested("
        ));
        assertThat(completed)
                .contains("auditOutbox.completed(");
        assertThat(completedAudit)
                .contains("ROW_EVALUATION_COMPLETED")
                .contains("audit.rowEvaluationCompleted(")
                .contains("attemptId(job)")
                .contains("humanInitiatorId");
        assertThat(failed)
                .contains("auditOutbox")
                .contains(".failed(");
        assertThat(failedAudit)
                .contains("ROW_EVALUATION_FAILED")
                .contains("rowEvaluationFailed(")
                .contains("attemptId(")
                .contains("humanInitiatorId");
        assertThat(source)
                .contains("command.actor_id")
                .contains("command.id = job.last_command_id")
                .contains("FOR UPDATE OF job");
    }

    private static String source() throws IOException {
        return Files.readString(SOURCE)
                .replace("\r\n", "\n")
                .replace('\r', '\n');
    }

    private static String method(
            String source,
            String start,
            String end
    ) {
        int startIndex = source.indexOf(start);
        int endIndex = source.indexOf(end, startIndex + start.length());
        assertThat(startIndex).as("method start %s", start).isNotNegative();
        assertThat(endIndex).as("method end %s", end)
                .isGreaterThan(startIndex);
        return source.substring(startIndex, endIndex);
    }
}
