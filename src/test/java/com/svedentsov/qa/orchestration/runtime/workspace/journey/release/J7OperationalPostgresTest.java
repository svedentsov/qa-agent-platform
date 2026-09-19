package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import reactor.core.publisher.Mono;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.J7OperationalPostgresFixture.CANDIDATE_ID;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseContracts.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.junit.jupiter.api.Assertions.assertThrows;

@Testcontainers(disabledWithoutDocker = true)
class J7OperationalPostgresTest {

    private static final DockerImageName PGVECTOR_IMAGE = DockerImageName
        .parse("pgvector/pgvector:pg16")
        .asCompatibleSubstituteFor("postgres");

    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(PGVECTOR_IMAGE)
        .withDatabaseName("qa_agent_platform")
        .withUsername("qa")
        .withPassword("qa");

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    @Test
    void executesDurableSelectionApprovalAndPublicationWithFailClosedReplays() throws Exception {
        migrate();
        J7OperationalPostgresFixture fixture =
            new J7OperationalPostgresFixture(postgres, mapper);
        Instant fixtureStart = Instant.now().minus(Duration.ofHours(2))
            .truncatedTo(ChronoUnit.SECONDS);
        J7OperationalPostgresFixture.Scope conservativeScope;
        J7OperationalPostgresFixture.ReleaseRun conservativeRun;
        J7OperationalPostgresFixture.CapturedSelectionContext conservativeCapture;
        Map<JourneySource, UUID> conservativeSourceRuns;
        J7OperationalPostgresFixture.Scope goScope;
        J7OperationalPostgresFixture.ReleaseRun goRun;
        J7OperationalPostgresFixture.CapturedSelectionContext goCapture;
        Map<JourneySource, UUID> goSourceRuns;
        try (Connection connection = fixture.connection()) {
            conservativeScope = fixture.seedWorkspace(connection, "qa-lead-requester");
            conservativeSourceRuns = fixture.seedCompleteSourceRuns(
                connection, conservativeScope, fixtureStart,
                J7OperationalPostgresFixture.EvidenceProfile.NOT_EVALUATED);
            conservativeRun = fixture.seedReleaseRun(
                connection, conservativeScope, fixtureStart.plusSeconds(1_000),
                "qa-lead-requester");
            conservativeCapture = fixture.captureSelectionContext(
                connection, conservativeScope, conservativeSourceRuns, "qa-lead-requester",
                "j7-operational-selection-context");

            goScope = fixture.seedWorkspace(connection, "qa-lead-go-requester");
            goSourceRuns = fixture.seedCompleteSourceRuns(
                connection, goScope, fixtureStart.plusSeconds(2_000),
                J7OperationalPostgresFixture.EvidenceProfile.PASS);
            goRun = fixture.seedReleaseRun(
                connection, goScope, fixtureStart.plusSeconds(3_000),
                "qa-lead-go-requester");
            goCapture = fixture.captureSelectionContext(
                connection, goScope, goSourceRuns, "qa-lead-go-requester",
                "j7-operational-go-selection-context");
        }
        Instant asOf = conservativeCapture.asOf();

        Stack stack = stack(fixture);
        ReleaseEvidenceSelectionRegistry.RegistrationCommand registration =
            fixture.registration(
                conservativeScope, conservativeRun, conservativeCapture,
                conservativeSourceRuns, CANDIDATE_ID);

        assertIncompleteSelectionIsRejectedBeforeStorage(
            fixture, conservativeScope, conservativeRun, conservativeCapture,
            conservativeSourceRuns);
        assertForeignAndDamagedRunsAreRejected(
            fixture, stack.registry(), conservativeScope, conservativeRun,
            conservativeCapture, conservativeSourceRuns, fixtureStart);

        ReleaseEvidenceSelectionRegistry.RegisteredSelection selected =
            stack.registry().register(registration).block();
        assertThat(selected).isNotNull();
        assertThat(selected.createdNew()).isTrue();
        assertThat(selected.sourceRunIds())
            .containsExactlyInAnyOrderEntriesOf(conservativeSourceRuns);
        try (Connection connection = fixture.connection()) {
            assertThat(fixture.count(connection, """
                SELECT COUNT(*) FROM agent_release_evidence_selection_runs
                WHERE selection_id = ?
                """, selected.selectionId())).isEqualTo(6);
        }

        List<EvidenceReadResult> actualReads = new ArrayList<>();
        for (JourneySource source : JourneySource.values()) {
            EvidenceQuery query = query(selected.scope(), asOf, stack.hashing());
            EvidenceReadResult read = stack.registry().read(source, query).block();
            assertThat(read).isNotNull();
            assertThat(read.status()).isEqualTo(ReadStatus.PRESENT);
            assertThat(read.bundle().artifacts()).hasSize(2);
            assertThat(read.bundle().sourceWatermark())
                .startsWith("j7-v2:selection:" + selected.selectionId()
                    + ":workspace-run:" + selected.sourceRunIds().get(source) + ":binding:")
                .matches("j7-v2:selection:[0-9a-f-]{36}:workspace-run:"
                    + "[0-9a-f-]{36}:binding:[0-9a-f]{64}")
                .hasSizeLessThanOrEqualTo(200);
            actualReads.add(read);
        }
        assertThat(actualReads).extracting(EvidenceReadResult::source)
            .containsExactlyInAnyOrder(JourneySource.values());

        AssessCommand command = new AssessCommand(
            UUID.randomUUID(), UUID.randomUUID(), selected.scope(), asOf,
            ReleaseGatePolicy.POLICY_VERSION);
        ReleaseGateAssessment assessment = stack.service().assess(command).block();
        assertThat(assessment).isNotNull();
        assertThat(assessment.snapshot().reads()).hasSize(5);
        // В J2 явно записано NOT_EVALUATED: остальные настоящие доказательства
        // не имеют права превратить неизвестный результат в разрешение на выпуск.
        assertThat(assessment.decision().outcome()).isEqualTo(ReleaseOutcome.NOT_EVALUATED);

        ReviewFlow reviewed = approveThroughExactDurablePause(
            fixture, stack, assessment, conservativeRun,
            "qa-lead-requester", "qa-lead-reviewer", "review-operational");
        ReleasePublicationGateway.PublicationReceipt conservativeReceipt =
            stack.publisher().publish(assessment, reviewed.verifiedReview()).block();
        assertThat(conservativeReceipt).isNotNull();
        assertThat(conservativeReceipt.outcome()).isEqualTo(ReleaseOutcome.NOT_EVALUATED);
        assertThat(conservativeReceipt.releaseAuthorized()).isFalse();

        // Новый набор объектов имитирует перезапуск приложения; PostgreSQL остаётся
        // источником истины для выбора, решения, проверки человеком и публикации.
        Stack restarted = stack(fixture);
        ReleaseEvidenceSelectionRegistry.RegisteredSelection replayedSelection =
            restarted.registry().register(registration).block();
        assertThat(replayedSelection).isNotNull();
        assertThat(replayedSelection.createdNew()).isFalse();
        assertThat(replayedSelection).isEqualTo(new ReleaseEvidenceSelectionRegistry.RegisteredSelection(
            selected.selectionId(), selected.scope(), selected.sessionId(), selected.asOf(),
            selected.selectionHash(), selected.candidateArtifactId(), selected.candidateArtifactHash(),
            selected.evidenceArtifactId(), selected.evidenceArtifactHash(),
            selected.sourceRunIds(), false));
        ReleaseGateAssessment replayedAssessment = restarted.service().assess(command).block();
        assertThat(replayedAssessment).isEqualTo(assessment);
        DecisionReviewClaim replayedClaim = restarted.approvals()
            .approvedClaim(replayedAssessment).block();
        VerifiedDecisionReview replayedReview = restarted.service()
            .review(replayedAssessment, replayedClaim).block();
        ReleasePublicationGateway.PublicationReceipt replayedReceipt = restarted.publisher()
            .publish(replayedAssessment, replayedReview).block();
        assertThat(replayedReceipt).isEqualTo(conservativeReceipt);

        ReleaseEvidenceSelectionRegistry.RegistrationCommand goRegistration =
            fixture.registration(goScope, goRun, goCapture, goSourceRuns, CANDIDATE_ID);
        ReleaseEvidenceSelectionRegistry.RegisteredSelection goSelected = restarted.registry()
            .register(goRegistration).block();
        assertThat(goSelected).isNotNull();
        assertThat(goSelected.createdNew()).isTrue();

        // GO получается только из десяти связанных артефактов пяти источников,
        // прочитанных тем же реестром доказательств после перезапуска.
        AssessCommand goCommand = new AssessCommand(
            UUID.randomUUID(), UUID.randomUUID(), goSelected.scope(), goCapture.asOf(),
            ReleaseGatePolicy.POLICY_VERSION);
        ReleaseGateAssessment goAssessment = restarted.service().assess(goCommand).block();
        assertThat(goAssessment).isNotNull();
        assertThat(goAssessment.decision().outcome()).isEqualTo(ReleaseOutcome.GO);
        ReviewFlow goReviewed = approveThroughExactDurablePause(
            fixture, restarted, goAssessment, goRun,
            "qa-lead-go-requester", "qa-lead-go-reviewer", "review-go");
        ReleasePublicationGateway.PublicationReceipt goReceipt = restarted.publisher()
            .publish(goAssessment, goReviewed.verifiedReview()).block();
        assertThat(goReceipt).isNotNull();
        assertThat(goReceipt.outcome()).isEqualTo(ReleaseOutcome.GO);
        assertThat(goReceipt.releaseAuthorized()).isTrue();

        Stack afterPublicationRestart = stack(fixture);
        ReleasePublicationGateway.PublicationReceipt goReplay = afterPublicationRestart.publisher()
            .publish(goAssessment, goReviewed.verifiedReview()).block();
        assertThat(goReplay).isEqualTo(goReceipt);

        assertOnlyGoIsAuthorizedAndRecordsAreAppendOnly(
            fixture, selected, assessment, reviewed, conservativeReceipt,
            goAssessment, goReviewed, goReceipt);
    }

    @Test
    void realFailedJ5ScenarioProducesNoGoAfterReplayAndRestart() throws Exception {
        migrate();
        J7OperationalPostgresFixture fixture =
            new J7OperationalPostgresFixture(postgres, mapper);
        Instant fixtureStart = Instant.now().minus(Duration.ofHours(3))
            .truncatedTo(ChronoUnit.SECONDS);
        J7OperationalPostgresFixture.Scope scope;
        J7OperationalPostgresFixture.ReleaseRun releaseRun;
        J7OperationalPostgresFixture.CapturedSelectionContext captured;
        Map<JourneySource, UUID> sourceRuns;
        try (Connection connection = fixture.connection()) {
            scope = fixture.seedWorkspace(connection, "qa-lead-no-go-requester");
            sourceRuns = fixture.seedCompleteSourceRuns(
                connection, scope, fixtureStart,
                J7OperationalPostgresFixture.EvidenceProfile.NO_GO);
            releaseRun = fixture.seedReleaseRun(
                connection, scope, fixtureStart.plusSeconds(1_000),
                "qa-lead-no-go-requester");
            captured = fixture.captureSelectionContext(
                connection, scope, sourceRuns, "qa-lead-no-go-requester",
                "j7-operational-no-go-selection-context");
        }

        Stack stack = stack(fixture);
        ReleaseEvidenceSelectionRegistry.RegistrationCommand registration =
            fixture.registration(scope, releaseRun, captured, sourceRuns, CANDIDATE_ID);
        ReleaseEvidenceSelectionRegistry.RegisteredSelection selected = stack.registry()
            .register(registration).block();
        assertThat(selected).isNotNull();

        EvidenceReadResult securityRead = stack.registry().read(
            JourneySource.J5_SECURITY,
            query(selected.scope(), captured.asOf(), stack.hashing())).block();
        assertThat(securityRead).isNotNull();
        assertThat(securityRead.status()).isEqualTo(ReadStatus.PRESENT);
        assertThat(securityRead.bundle().artifacts())
            .allMatch(artifact -> artifact.evaluation() == EvidenceEvaluation.FAILED);

        AssessCommand command = new AssessCommand(
            UUID.randomUUID(), UUID.randomUUID(), selected.scope(), captured.asOf(),
            ReleaseGatePolicy.POLICY_VERSION);
        ReleaseGateAssessment assessment = stack.service().assess(command).block();
        assertThat(assessment).isNotNull();
        assertThat(assessment.decision().outcome()).isEqualTo(ReleaseOutcome.NO_GO);

        Stack restarted = stack(fixture);
        ReleaseEvidenceSelectionRegistry.RegisteredSelection replayed = restarted.registry()
            .register(registration).block();
        assertThat(replayed).isNotNull();
        assertThat(replayed.createdNew()).isFalse();
        assertThat(restarted.service().assess(command).block()).isEqualTo(assessment);
    }

    @Test
    void doesNotExposeCapturedEvidenceWhenReceiptTrustBindingIsInvalid() throws Exception {
        migrate();
        J7OperationalPostgresFixture fixture =
            new J7OperationalPostgresFixture(postgres, mapper);
        Instant fixtureStart = Instant.now().minus(Duration.ofHours(2))
            .truncatedTo(ChronoUnit.SECONDS);
        J7OperationalPostgresFixture.Scope scope;
        Map<JourneySource, UUID> validRuns;
        try (Connection connection = fixture.connection()) {
            scope = fixture.seedWorkspace(connection, "j7-receipt-validator");
            validRuns = fixture.seedCompleteSourceRuns(connection, scope, fixtureStart);
        }

        Stack stack = stack(fixture);
        int index = 0;
        for (J7OperationalPostgresFixture.SourceReceiptMutation mutation : List.of(
            J7OperationalPostgresFixture.SourceReceiptMutation.FOREIGN_SESSION,
            J7OperationalPostgresFixture.SourceReceiptMutation.VERIFIER_MISMATCH,
            J7OperationalPostgresFixture.SourceReceiptMutation.EVIDENCE_HASH_MISMATCH,
            J7OperationalPostgresFixture.SourceReceiptMutation.INVALID_VERIFICATION_ID)) {
            Map<JourneySource, UUID> selectedRuns = new EnumMap<>(validRuns);
            J7OperationalPostgresFixture.ReleaseRun releaseRun;
            J7OperationalPostgresFixture.CapturedSelectionContext captured;
            try (Connection connection = fixture.connection()) {
                UUID invalidJ1 = fixture.seedSourceRun(
                    connection, scope, JourneySource.J1_REQUIREMENTS,
                    fixtureStart.plusSeconds(1_200L + index * 60L), mutation);
                selectedRuns.put(JourneySource.J1_REQUIREMENTS, invalidJ1);
                releaseRun = fixture.seedReleaseRun(
                    connection, scope,
                    fixtureStart.plusSeconds(1_800L + index * 60L),
                    "j7-receipt-validator");
                captured = fixture.captureSelectionContext(
                    connection, scope, selectedRuns, "j7-receipt-validator",
                    "j7-invalid-receipt-" + mutation.name().toLowerCase());
            }

            ReleaseEvidenceSelectionRegistry.RegisteredSelection selected = stack.registry()
                .register(fixture.registration(
                    scope, releaseRun, captured, selectedRuns, CANDIDATE_ID))
                .block();
            assertThat(selected).isNotNull();

            EvidenceReadResult read = stack.registry().read(
                JourneySource.J1_REQUIREMENTS,
                query(selected.scope(), captured.asOf(), stack.hashing())).block();
            assertThat(read).isNotNull();
            assertThat(read.status()).as(mutation.name()).isEqualTo(ReadStatus.UNAVAILABLE);
            assertThat(read.bundle()).as(mutation.name()).isNull();
            assertThat(read.reasonCode()).as(mutation.name())
                .isEqualTo("J7_J1_REQUIREMENTS_LEDGER_READ_FAILED");
            index++;
        }
    }

    private void assertIncompleteSelectionIsRejectedBeforeStorage(
        J7OperationalPostgresFixture fixture,
        J7OperationalPostgresFixture.Scope scope,
        J7OperationalPostgresFixture.ReleaseRun run,
        J7OperationalPostgresFixture.CapturedSelectionContext captured,
        Map<JourneySource, UUID> complete
    ) {
        Map<JourneySource, UUID> incomplete = new EnumMap<>(complete);
        incomplete.remove(JourneySource.J6_TEST_DATA);
        IllegalArgumentException error = assertThrows(
            IllegalArgumentException.class,
            () -> fixture.registration(
                scope, run, captured, incomplete, "candidate-incomplete"));
        assertThat(error).hasMessageContaining("exactly five unique supported source runs are required");
    }

    private void assertForeignAndDamagedRunsAreRejected(
        J7OperationalPostgresFixture fixture,
        ReleaseEvidenceSelectionRegistry registry,
        J7OperationalPostgresFixture.Scope scope,
        J7OperationalPostgresFixture.ReleaseRun releaseRun,
        J7OperationalPostgresFixture.CapturedSelectionContext captured,
        Map<JourneySource, UUID> complete,
        Instant fixtureStart
    ) throws Exception {
        J7OperationalPostgresFixture.Scope foreignScope;
        UUID foreignJ6;
        UUID damagedJ6;
        try (Connection connection = fixture.connection()) {
            foreignScope = fixture.seedWorkspace(connection, "foreign-requester");
            foreignJ6 = fixture.seedSourceRun(
                connection, foreignScope, JourneySource.J6_TEST_DATA,
                fixtureStart.plusSeconds(600), true);
            damagedJ6 = fixture.seedSourceRun(
                connection, scope, JourneySource.J6_TEST_DATA,
                fixtureStart.plusSeconds(700), false);
        }

        Map<JourneySource, UUID> foreign = new EnumMap<>(complete);
        foreign.put(JourneySource.J6_TEST_DATA, foreignJ6);
        assertStorageRejected(() -> registry.register(fixture.registration(
            scope, releaseRun, captured, foreign, CANDIDATE_ID)).block());

        Map<JourneySource, UUID> damaged = new EnumMap<>(complete);
        damaged.put(JourneySource.J6_TEST_DATA, damagedJ6);
        assertStorageRejected(() -> registry.register(fixture.registration(
            scope, releaseRun, captured, damaged, CANDIDATE_ID)).block());

        try (Connection connection = fixture.connection()) {
            assertThat(fixture.count(connection,
                """
                    SELECT COUNT(*) FROM agent_release_evidence_selections
                    WHERE workspace_id = ?
                    """, scope.workspaceId())).isZero();
        }
    }

    private ReviewFlow approveThroughExactDurablePause(
        J7OperationalPostgresFixture fixture,
        Stack stack,
        ReleaseGateAssessment assessment,
        J7OperationalPostgresFixture.ReleaseRun run,
        String requester,
        String reviewer,
        String idempotencyKey
    ) throws Exception {
        UUID requestId = UUID.randomUUID();
        UUID reviewId = UUID.randomUUID();
        ReleaseGateApprovalCoordinator.ReviewRequest request = stack.approvals().register(
            new ReleaseGateApprovalCoordinator.ReviewRegistration(
                requestId, reviewId, run.runId(), run.decisionStepId(), assessment)).block();
        assertThat(request).isNotNull();
        assertThat(request.publicationTaskId()).isEqualTo(run.publicationTaskId());
        assertThat(request.publicationStepId()).isEqualTo(run.publicationStepId());

        ReleaseGateApprovalCoordinator.PauseWaitResult waiting = stack.approvals().waitForApproval(
            new ReleaseGateApprovalCoordinator.PauseWaitCommand(
                requestId, run.publicationTaskId(), "j7-publication-worker", 1L)).block();
        assertThat(waiting).isNotNull();
        assertThat(waiting.taskStatus()).isEqualTo("WAITING_APPROVAL");
        assertThat(waiting.reviewState()).isEqualTo("PENDING");
        assertThat(waiting.resumedNew()).isFalse();

        try (Connection connection = fixture.connection()) {
            assertThat(fixture.scalar(connection,
                "SELECT status FROM agent_runtime_tasks WHERE id = ?",
                run.publicationTaskId())).isEqualTo("WAITING_APPROVAL");
            assertThat(fixture.scalar(connection,
                "SELECT blocked_reason FROM agent_runtime_tasks WHERE id = ?",
                run.publicationTaskId())).isEqualTo("J7_QA_LEAD_REVIEW_PENDING");
            assertThat(fixture.scalar(connection,
                "SELECT status FROM agent_runtime_tasks WHERE id = ?",
                run.decisionTaskId())).isEqualTo("RUNNING");
            assertThat(fixture.count(connection, """
                SELECT COUNT(*) FROM agent_runtime_tasks
                WHERE board_id = ? AND status = 'WAITING_APPROVAL'
                """, assessment.snapshot().scope().taskBoardId())).isEqualTo(1);
        }

        ReleaseGateApprovalCoordinator.ReviewDecisionCommand decision =
            new ReleaseGateApprovalCoordinator.ReviewDecisionCommand(
                requestId, ReviewDisposition.ACKNOWLEDGED,
                "Проверены точные доказательства выпуска", idempotencyKey);
        Throwable selfApproval = catchThrowable(() -> stack.security().runAs(
            RequestIdentity.authenticated(requester, requester, List.of("ROLE_QA_LEAD"),
                List.of(), List.of(), List.of()), stack.approvals().decide(decision)).block());
        assertThat(selfApproval).isNotNull();
        assertThat(rootMessage(selfApproval))
            .contains("J7 review requires another unexpired QA lead");

        ReleaseGateApprovalCoordinator.ReviewView view = stack.security().runAs(
            RequestIdentity.authenticated(reviewer, reviewer, List.of("ROLE_QA_LEAD"),
                List.of(), List.of(), List.of()), stack.approvals().decide(decision)).block();
        assertThat(view).isNotNull();
        assertThat(view.state()).isEqualTo(ReleaseGateApprovalCoordinator.ReviewState.ACKNOWLEDGED);
        assertThat(view.reviewerSubject()).isEqualTo(reviewer);

        // Точный повтор решения не создаёт второе событие продолжения.
        ReleaseGateApprovalCoordinator.ReviewView replayedView = stack.security().runAs(
            RequestIdentity.authenticated(reviewer, reviewer, List.of("ROLE_QA_LEAD"),
                List.of(), List.of(), List.of()), stack.approvals().decide(decision)).block();
        assertThat(replayedView).isNotNull();
        assertThat(replayedView.request()).isEqualTo(view.request());
        assertThat(replayedView.authorityDecisionId()).isEqualTo(view.authorityDecisionId());
        assertThat(replayedView.serverReceiptHash()).isEqualTo(view.serverReceiptHash());
        ReleaseGateApprovalCoordinator.PauseWaitResult resumed = stack.approvals().waitForApproval(
            new ReleaseGateApprovalCoordinator.PauseWaitCommand(
                requestId, run.publicationTaskId(), "j7-publication-worker", 1L)).block();
        assertThat(resumed).isNotNull();
        assertThat(resumed.taskStatus()).isEqualTo("QUEUED");
        assertThat(resumed.reviewState()).isEqualTo("ACKNOWLEDGED");
        assertThat(resumed.resumedNew()).isFalse();

        try (Connection connection = fixture.connection()) {
            assertThat(fixture.scalar(connection,
                "SELECT status FROM agent_runtime_tasks WHERE id = ?",
                run.publicationTaskId())).isEqualTo("QUEUED");
            assertThat(fixture.count(connection, """
                SELECT COUNT(*) FROM agent_release_gate_review_resume_events
                WHERE request_id = ? AND publication_task_id = ? AND publication_step_id = ?
                """, requestId, run.publicationTaskId(), run.publicationStepId())).isEqualTo(1);
            assertThat(fixture.count(connection, """
                SELECT COUNT(*) FROM agent_release_gate_review_authority_decisions
                WHERE request_id = ? AND reviewer_subject = ?
                """, requestId, reviewer)).isEqualTo(1);
        }

        DecisionReviewClaim claim = stack.approvals().approvedClaim(assessment).block();
        assertThat(claim).isNotNull();
        assertThat(claim.reviewerSubject()).isEqualTo(reviewer);
        VerifiedDecisionReview review = stack.service().review(assessment, claim).block();
        assertThat(review).isNotNull();
        return new ReviewFlow(requestId, reviewId, claim, review);
    }

    private void assertOnlyGoIsAuthorizedAndRecordsAreAppendOnly(
        J7OperationalPostgresFixture fixture,
        ReleaseEvidenceSelectionRegistry.RegisteredSelection selected,
        ReleaseGateAssessment conservativeAssessment,
        ReviewFlow conservativeReview,
        ReleasePublicationGateway.PublicationReceipt conservativeReceipt,
        ReleaseGateAssessment goAssessment,
        ReviewFlow goReview,
        ReleasePublicationGateway.PublicationReceipt goReceipt
    ) throws Exception {
        try (Connection connection = fixture.connection()) {
            assertThat(fixture.count(connection,
                "SELECT COUNT(*) FROM agent_release_gate_publications")).isEqualTo(2);
            assertThat(fixture.count(connection, """
                SELECT COUNT(*) FROM agent_release_gate_publications
                WHERE release_authorized IS DISTINCT FROM (outcome = 'GO')
                """)).isZero();
            assertThat(fixture.count(connection, """
                SELECT COUNT(*) FROM agent_release_gate_publications
                WHERE outcome = 'GO' AND release_authorized
                """)).isEqualTo(1);
            assertThat(fixture.count(connection, """
                SELECT COUNT(*) FROM agent_release_gate_publications
                WHERE outcome <> 'GO' AND NOT release_authorized
                """)).isEqualTo(1);

            assertMutationRejected(connection,
                "UPDATE agent_release_evidence_selections SET environment = environment WHERE selection_id = ?",
                selected.selectionId());
            assertMutationRejected(connection,
                "DELETE FROM agent_release_evidence_selections WHERE selection_id = ?",
                selected.selectionId());
            assertMutationRejected(connection,
                "UPDATE agent_release_evidence_selection_runs SET bound_at = bound_at WHERE selection_id = ?",
                selected.selectionId());
            assertMutationRejected(connection,
                "DELETE FROM agent_release_evidence_selection_runs WHERE selection_id = ?",
                selected.selectionId());
            assertMutationRejected(connection,
                "UPDATE agent_release_evidence_snapshots SET as_of = as_of WHERE snapshot_id = ?",
                conservativeAssessment.snapshot().snapshotId());
            assertMutationRejected(connection,
                "DELETE FROM agent_release_evidence_snapshots WHERE snapshot_id = ?",
                conservativeAssessment.snapshot().snapshotId());
            assertMutationRejected(connection,
                "UPDATE agent_release_gate_decisions SET decided_at = decided_at WHERE decision_id = ?",
                goAssessment.decision().decisionId());
            assertMutationRejected(connection,
                "DELETE FROM agent_release_gate_decisions WHERE decision_id = ?",
                goAssessment.decision().decisionId());
            assertMutationRejected(connection,
                "UPDATE agent_release_gate_review_requests SET expires_at = expires_at WHERE request_id = ?",
                conservativeReview.requestId());
            assertMutationRejected(connection,
                "DELETE FROM agent_release_gate_review_requests WHERE request_id = ?",
                conservativeReview.requestId());
            assertMutationRejected(connection, """
                UPDATE agent_release_gate_review_authority_decisions
                SET reviewed_at = reviewed_at WHERE request_id = ?
                """, conservativeReview.requestId());
            assertMutationRejected(connection,
                "DELETE FROM agent_release_gate_review_authority_decisions WHERE request_id = ?",
                conservativeReview.requestId());
            assertMutationRejected(connection, """
                UPDATE agent_release_gate_review_resume_events
                SET resumed_at = resumed_at WHERE request_id = ?
                """, conservativeReview.requestId());
            assertMutationRejected(connection,
                "DELETE FROM agent_release_gate_review_resume_events WHERE request_id = ?",
                conservativeReview.requestId());
            assertMutationRejected(connection,
                "UPDATE agent_release_gate_reviews SET verified_at = verified_at WHERE review_id = ?",
                goReview.reviewId());
            assertMutationRejected(connection,
                "DELETE FROM agent_release_gate_reviews WHERE review_id = ?",
                goReview.reviewId());
            assertMutationRejected(connection,
                "UPDATE agent_release_gate_publications SET published_at = published_at WHERE publication_id = ?",
                conservativeReceipt.publicationId());
            assertMutationRejected(connection,
                "DELETE FROM agent_release_gate_publications WHERE publication_id = ?",
                goReceipt.publicationId());
        }
    }

    private Stack stack(J7OperationalPostgresFixture fixture) {
        DatabaseClient database = fixture.databaseClient();
        SecurityContextAccessor security = new SecurityContextAccessor("");
        ReleaseHashing hashing = new ReleaseHashing(mapper);
        ReleaseEvidenceSelectionRegistry registry =
            new ReleaseEvidenceSelectionRegistry(database, mapper);
        PostgresReleaseGateRepository repository =
            new PostgresReleaseGateRepository(database, mapper);
        ReleaseGateApprovalCoordinator approvals =
            new ReleaseGateApprovalCoordinator(database, security, mapper);
        ReleaseGateService service = new ReleaseGateService(
            registryPorts(registry), approvals, approvals, repository, hashing);
        PostgresLocalReleasePublicationGateway publisher =
            new PostgresLocalReleasePublicationGateway(database, mapper);
        return new Stack(
            security, hashing, registry, repository, approvals, service, publisher);
    }

    private List<ReleaseEvidencePort> registryPorts(ReleaseEvidenceSelectionRegistry registry) {
        return java.util.Arrays.stream(JourneySource.values())
            .<ReleaseEvidencePort>map(source -> new RegistryPort(registry, source))
            .toList();
    }

    private EvidenceQuery query(ReleaseScope scope, Instant asOf, ReleaseHashing hashing) {
        EvidenceQuery draft = new EvidenceQuery(
            scope, asOf, ReleaseGatePolicy.POLICY_VERSION, ZERO_SHA256);
        return new EvidenceQuery(
            draft.scope(), draft.asOf(), draft.policyVersion(), hashing.queryHash(draft));
    }

    private void assertStorageRejected(ThrowingCall call) {
        Throwable error = catchThrowable(call::run);
        assertThat(error).isInstanceOf(ReleaseGateException.class);
        assertThat(((ReleaseGateException) error).code())
            .isEqualTo(ReleaseFailureCode.STORAGE_REJECTED);
    }

    private void assertMutationRejected(
        Connection connection,
        String sql,
        Object parameter
    ) {
        SQLException error = assertThrows(SQLException.class, () -> {
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                statement.setObject(1, parameter);
                statement.executeUpdate();
            }
        });
        assertThat(error.getSQLState()).isEqualTo("23514");
    }

    private String rootMessage(Throwable error) {
        Throwable current = error;
        while (current.getCause() != null) current = current.getCause();
        return String.valueOf(current.getMessage());
    }

    private void migrate() {
        Flyway.configure()
            .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
            .locations("classpath:db/migration")
            .load()
            .migrate();
    }

    private record RegistryPort(
        ReleaseEvidenceSelectionRegistry registry,
        JourneySource source
    ) implements ReleaseEvidencePort {
        @Override
        public Mono<EvidenceReadResult> read(EvidenceQuery query) {
            return registry.read(source, query);
        }
    }

    private record Stack(
        SecurityContextAccessor security,
        ReleaseHashing hashing,
        ReleaseEvidenceSelectionRegistry registry,
        PostgresReleaseGateRepository repository,
        ReleaseGateApprovalCoordinator approvals,
        ReleaseGateService service,
        PostgresLocalReleasePublicationGateway publisher
    ) {
    }

    private record ReviewFlow(
        UUID requestId,
        UUID reviewId,
        DecisionReviewClaim claim,
        VerifiedDecisionReview verifiedReview
    ) {
    }

    @FunctionalInterface
    private interface ThrowingCall {
        void run() throws Exception;
    }
}
