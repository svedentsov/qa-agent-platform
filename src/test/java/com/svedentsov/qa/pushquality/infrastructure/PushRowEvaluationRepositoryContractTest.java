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
    private static final Path STORED_FINDING_MAPPER_SOURCE = Path.of(
            "src/main/java/com/svedentsov/qa/pushquality/"
                    + "infrastructure/r2dbc/"
                    + "PushStoredPlanFindingRowMapper.java"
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
                        + "            .PushWorkerLeaseMetricsPort.QueueSnapshot> "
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
                        "PostgresPushWorkerQueueSnapshotMapper.map(row)"
                );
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
    void queuedRevisionStartsWithReadableIncompleteRemediation()
            throws IOException {
        String insert = method(
                source(),
                "private Mono<Void> insertQueuedEvaluation(",
                "private Mono<Void> insertCommand("
        );

        assertThat(source())
                .contains("INCOMPLETE_IMPROVEMENT_PLAN")
                .contains("\"status\": \"NOT_AVAILABLE\"")
                .contains(
                        "\"reasonCode\": "
                                + "\"SEMANTIC_EVALUATION_INCOMPLETE\""
                )
                .contains("\"generatedRewriteAvailable\": false")
                .contains(
                        "\"definitionVersion\": "
                                + "\"push-remediation-v1\""
                );
        assertThat(insert)
                .contains("CAST(:improvementPlan AS jsonb)")
                .contains("\"improvementPlan\",")
                .contains("INCOMPLETE_IMPROVEMENT_PLAN")
                .doesNotContain("'{}'::jsonb, NULL");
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
    void individualCompletionRebuildsPlanFromPersistedSemanticFindings()
            throws IOException {
        String source = source();
        String completion = method(
                source,
                "public Mono<Boolean> complete(",
                "public Mono<Boolean> scheduleRetry("
        );
        String loader = method(
                source,
                "private Mono<ImprovementPlan> "
                        + "loadCompletionImprovementPlan(",
                "private Mono<Void> insertReviewProjection("
        );
        String mapper = Files.readString(STORED_FINDING_MAPPER_SOURCE);
        String terminalUpdate = method(
                source,
                "private Mono<Void> completeEvaluation(",
                "private Mono<Void> completeJob("
        );

        assertThat(completion.indexOf("insertCompletionFacts("))
                .isLessThan(completion.indexOf(
                        "loadCompletionImprovementPlan("
                ));
        assertThat(completion.indexOf(
                "loadCompletionImprovementPlan("
        )).isLessThan(completion.indexOf("completeEvaluation("));
        assertThat(loader)
                .contains(
                        "FROM push_evaluation_findings",
                        "\"DETERMINISTIC\"",
                        "\"SEMANTIC\"",
                        "completion.semantic()",
                        ".acceptedFindingCount()",
                        "improvementPlans.assembleStored(",
                        "storedPlanFindings.map(row)"
                );
        assertThat(mapper)
                .contains(
                        "new Remediation(",
                        "remediation_target_fields",
                        "remediation_constraints_json",
                        "RemediationReason.CONFLICTING_REMEDIATIONS",
                        "new StoredFinding("
                );
        assertThat(terminalUpdate)
                .contains("jsonCodec.write(")
                .contains("improvementPlan")
                .doesNotContain("remediation.improvementPlan()");
    }

    @Test
    void semanticAuthorityIsExactAndEndsWhenRevisionIsTerminal()
            throws IOException {
        String source = Files.readString(APPROVAL_SOURCE);

        assertThat(source)
                .contains(
                        "revision.approval_id =",
                        "approval.id",
                        "revision.status =",
                        "'EVALUATING'",
                        "batch.task_input_fingerprint =",
                        ":taskInputFingerprint",
                        "batch.batch_fingerprint = :batchFingerprint"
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
                        "run.input_snapshot_json"
                )
                .doesNotContain("evaluation.calibration_profile_version");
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
