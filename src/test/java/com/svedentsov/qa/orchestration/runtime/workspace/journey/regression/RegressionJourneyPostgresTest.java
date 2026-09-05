package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.r2dbc.spi.ConnectionFactories;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import reactor.core.publisher.Flux;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class RegressionJourneyPostgresTest {

    private static final UUID READY_JOURNEY =
        UUID.fromString("21000000-0000-0000-0000-000000000021");
    private static final UUID NOT_EVALUATED_JOURNEY =
        UUID.fromString("22000000-0000-0000-0000-000000000022");
    private static final UUID BOARD_ID = UUID.fromString("11000000-0000-0000-0000-000000000011");
    private static final UUID WORKSPACE_TASK_ID = UUID.fromString("12000000-0000-0000-0000-000000000012");
    private static final UUID PLAN_TASK_ID = UUID.fromString("13000000-0000-0000-0000-000000000013");
    private static final UUID CI_TASK_ID = UUID.fromString("14000000-0000-0000-0000-000000000014");
    private static final UUID PLAN_STEP_ID = UUID.fromString("15000000-0000-0000-0000-000000000015");
    private static final UUID CI_STEP_ID = UUID.fromString("16000000-0000-0000-0000-000000000016");
    private static final UUID CI_REQUEST_ID = UUID.fromString("71000000-0000-0000-0000-000000000071");
    private static final String CI_KEY = "pg:j2:ci";
    private static final String CI_WORKER = "postgres-ci-worker";

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
        .withDatabaseName("qa_agent_platform")
        .withUsername("qa")
        .withPassword("qa");

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    @Test
    void assessmentsAndCiReceiptsAreExactlyBoundImmutableAndNullSafe() throws Exception {
        RegressionAssessment ready = assessment(READY_JOURNEY, "pg:j2:ready", true);
        VerifiedCiReceipt legacyV384Receipt = withReceiptIdentity(
            receipt(ready, "run-v384-legacy", syntheticApproval(ready)),
            UUID.fromString("75000000-0000-0000-0000-000000000075"),
            "run-v384-legacy"
        );
        try (Connection connection = connection()) {
            execute(connection, "CREATE EXTENSION IF NOT EXISTS pgcrypto");
            apply(connection, "V300__Create_agent_runtime_task_board.sql");
            apply(connection, "V315__Create_agent_task_workspaces.sql");
            apply(connection, "V316__Add_agent_task_workspace_routes.sql");
            apply(connection, "V341__Fence_agent_runtime_task_leases.sql");
            apply(connection, "V358__Version_workspace_route_definitions.sql");
            apply(connection, "V359__Create_durable_workspace_execution.sql");
            apply(connection, "V364__Create_impact_regression_journey.sql");
            apply(connection, "V384__Harden_impact_regression_json_bindings.sql");
            execute(connection, """
                    ALTER TABLE agent_runtime_tasks DROP CONSTRAINT chk_agent_runtime_tasks_status;
                    ALTER TABLE agent_runtime_tasks ADD CONSTRAINT chk_agent_runtime_tasks_status CHECK(status IN (
                        'QUEUED','CLAIMED','RUNNING','WAITING_APPROVAL','SUCCEEDED','FAILED','BLOCKED',
                        'CANCELLED','TIMED_OUT','SKIPPED'));
                    ALTER TABLE agent_task_workspace_step_events
                        DROP CONSTRAINT chk_agent_task_workspace_step_events_step_status;
                    ALTER TABLE agent_task_workspace_step_events
                        ADD CONSTRAINT chk_agent_task_workspace_step_events_step_status CHECK(
                            step_status IS NULL OR step_status IN (
                                'BLOCKED','QUEUED','CLAIMED','RUNNING','WAITING_APPROVAL','SUCCEEDED',
                                'FAILED','CANCELLED','TIMED_OUT','SKIPPED'))
                    """);
            seedWorkspace(connection);
        }

        PostgresRegressionJourneyRepository repository = repository();
        PostgresRegressionJourneyRepository restartedRepository = repository();
        assertThat(repository.appendAssessment(ready).block()).isEqualTo(ready);
        try (Connection connection = connection()) {
            appendLegacyV384Receipt(connection, "pg:j2:legacy-ci", legacyV384Receipt);
            apply(connection, "V385__Add_exact_j2_ci_approval_gate.sql");
            apply(connection, "V389__Separate_trusted_j2_ci_receipts.sql");
            assertLegacyV384ReceiptIsUntrusted(connection, legacyV384Receipt);
        }

        RegressionAssessment notEvaluated = assessment(
            NOT_EVALUATED_JOURNEY, "pg:j2:not-evaluated", false
        );

        assertThat(repository.appendAssessment(ready).block()).isEqualTo(ready);
        assertThat(repository.appendAssessment(ready).block()).isEqualTo(ready);
        assertThat(repository.appendAssessment(notEvaluated).block()).isEqualTo(notEvaluated);
        assertThat(repository.appendAssessment(notEvaluated).block()).isEqualTo(notEvaluated);
        assertThat(restartedRepository.appendAssessment(ready).block()).isEqualTo(ready);

        RegressionAssessment concurrent = withAssessmentIdentity(
            ready,
            UUID.fromString("28000000-0000-0000-0000-000000000028"),
            "pg:j2:concurrent"
        );
        assertThat(Flux.range(0, 8)
            .flatMap(index -> (index & 1) == 0
                ? repository.appendAssessment(concurrent)
                : restartedRepository.appendAssessment(concurrent), 8)
            .collectList()
            .block())
            .hasSize(8)
            .containsOnly(concurrent);

        RegressionAssessment conflictingAssessment = withAssessmentIdentity(
            ready,
            UUID.fromString("23000000-0000-0000-0000-000000000023"),
            ready.idempotencyKey()
        );
        assertThatThrownBy(() -> repository.appendAssessment(conflictingAssessment).block())
            .hasMessageContaining("Regression assessment idempotency payload mismatch");

        StoredApproval approval = approveReadyPlan(ready);
        VerifiedCiReceipt receipt = receipt(ready, "run-1001", approval);
            assertThat(repository.appendCiReceipt(
                ready.journeyId(), "pg:j2:ci", receipt
            ).block()).isEqualTo(receipt);
        assertThat(restartedRepository.appendCiReceipt(
            ready.journeyId(), "pg:j2:ci", receipt
        ).block()).isEqualTo(receipt);
        assertThat(repository.appendCiReceipt(
            ready.journeyId(), "pg:j2:ci", receipt
        ).block()).isEqualTo(receipt);

        VerifiedCiReceipt conflictingReceipt = withReceiptIdentity(
            receipt,
            UUID.fromString("82000000-0000-0000-0000-000000000082"),
            "run-1002"
        );
        assertThatThrownBy(() -> repository.appendCiReceipt(
            ready.journeyId(), "pg:j2:ci", conflictingReceipt
        ).block()).hasMessageContaining("Regression CI receipt idempotency payload mismatch");

        VerifiedCiReceipt reboundReceipt = withPlanBinding(
            receipt,
            UUID.fromString("83000000-0000-0000-0000-000000000083"),
            "run-1003",
            RegressionTestFixtures.sha("another-regression-plan")
        );
        assertThatThrownBy(() -> repository.appendCiReceipt(
            ready.journeyId(), "pg:j2:ci-wrong-plan", reboundReceipt
        ).block()).hasMessageContaining("CI receipt is not bound to the current exact approved J2 target");

        try (Connection connection = connection()) {
            assertAssessmentRows(connection, ready, notEvaluated);
            assertThat(count(connection, "agent_workspace_regression_assessments",
                "journey_id = '" + concurrent.journeyId() + "'"))
                .isEqualTo(1);
            assertReceiptRow(connection, receipt);
            assertThat(count(connection, "agent_workspace_regression_trusted_ci_receipts",
                "receipt_id = '" + receipt.receiptId() + "'"))
                .isEqualTo(1);
            assertAssessmentDatabaseGuards(connection, ready);
            assertReceiptDatabaseGuards(connection, receipt);
            assertApprovalTamperFailsClosed(connection, repository, ready, receipt);
        }
    }

    private RegressionAssessment assessment(UUID journeyId, String idempotencyKey, boolean ready) {
        RegressionJourneyProperties properties = new RegressionJourneyProperties();
        DiffSnapshot diff = RegressionTestFixtures.diff(ready);
        ChangeImpact impact = RegressionTestFixtures.impact(diff, true, false);
        AffectedTestSet affected = RegressionTestFixtures.affected(
            diff,
            impact,
            List.of(
                RegressionTestFixtures.test(
                    "test:orders", RiskLevel.HIGH,
                    Set.of(SelectionReason.DIRECT_FILE_MAPPING), true
                ),
                RegressionTestFixtures.test(
                    "test:contract-orders", RiskLevel.CRITICAL,
                    Set.of(SelectionReason.CONTRACT_MAPPING), true
                )
            ),
            List.of()
        );
        RegressionPlan plan = new RegressionSuitePrioritizer(properties)
            .prioritize(diff, impact, affected);
        Optional<SelectionOracle> oracle = ready
            ? Optional.of(RegressionTestFixtures.oracle(
                diff,
                Set.copyOf(plan.selectedTests().stream().map(PrioritizedTest::testId).toList()),
                Set.copyOf(plan.selectedTests().stream().map(PrioritizedTest::testId).toList()),
                true
            ))
            : Optional.empty();
        RegressionEvaluation evaluation = new RegressionSelectionEvaluator(properties)
            .evaluate(plan, oracle);
        RegressionAssessment unhashed = new RegressionAssessment(
            journeyId,
            RegressionTestFixtures.WORKSPACE_ID,
            idempotencyKey,
            diff,
            impact,
            affected,
            plan,
            evaluation,
            diff.observedAt(),
            "0".repeat(64)
        );
        RegressionAssessment result = new RegressionAssessment(
            unhashed.journeyId(), unhashed.workspaceId(), unhashed.idempotencyKey(),
            unhashed.diff(), unhashed.impact(), unhashed.affectedTests(), unhashed.plan(),
            unhashed.evaluation(), unhashed.createdAt(), RegressionHashing.assessmentHash(unhashed)
        );
        RegressionIntegrity.requireAssessment(result);
        return result;
    }

    private VerifiedCiReceipt receipt(
        RegressionAssessment assessment,
        String externalRunId,
        StoredApproval storedApproval
    ) {
        ServerCiApprovalClaim approvalClaim = storedApproval.claim();
        VerifiedCiApproval approval = storedApproval.verified();
        Instant requestedAt = approval.verifiedAt();
        RegressionCiReceiptVerifier verifier = new RegressionCiReceiptVerifier(
            new RegressionJourneyProperties()
        );
        CiExecutionCommand command = new CiExecutionCommand(
            assessment.journeyId(),
            CI_REQUEST_ID,
            UUID.fromString("81000000-0000-0000-0000-000000000081"),
            CI_STEP_ID,
            CI_KEY,
            approvalClaim.target().scopeHash(),
            approvalClaim.target().ciConfigurationHash(),
            assessment,
            approvalClaim,
            requestedAt
        );
        CiRunRequest request = verifier.request(command, approval);
        CiRunHandle handle = new CiRunHandle(
            "local-gradle", "qa-agent-platform", "test", externalRunId, 1,
            request.binding().bindingHash(), requestedAt.plusSeconds(1)
        );
        Instant startedAt = requestedAt.plusSeconds(2);
        Instant finishedAt = requestedAt.plusSeconds(12);
        Instant fetchedAt = requestedAt.plusSeconds(13);
        String resultDigest = RegressionTestFixtures.sha("postgres-ci-result");
        EvidenceRef evidence = new EvidenceRef(
            UUID.fromString("91000000-0000-0000-0000-000000000091"),
            EvidenceKind.CI_RUN,
            resultDigest,
            EvidenceIntegrity.VERIFIED,
            "local-artifact-store",
            "run:" + externalRunId,
            fetchedAt
        );
        AuthoritativeCiRun authoritative = new AuthoritativeCiRun(
            handle,
            request.binding(),
            request.orderedTestIds(),
            CiOutcome.SUCCEEDED,
            0,
            startedAt,
            finishedAt,
            resultDigest,
            List.of(evidence),
            fetchedAt
        );
        return verifier.verify(command, approval, request, handle, authoritative);
    }

    private StoredApproval syntheticApproval(RegressionAssessment assessment) {
        String scopeHash = RegressionTestFixtures.sha("legacy-postgres-workspace-scope");
        String configurationHash = RegressionTestFixtures.sha("legacy-postgres-ci-configuration");
        CiApprovalTarget draft = new CiApprovalTarget(
            scopeHash, assessment.workspaceId(), assessment.journeyId(), CI_STEP_ID,
            CI_REQUEST_ID, CI_KEY, assessment.assessmentHash(), assessment.plan().planHash(),
            assessment.plan().selectedTestSetHash(), configurationHash, "0".repeat(64)
        );
        CiApprovalTarget target = new CiApprovalTarget(
            draft.scopeHash(), draft.workspaceId(), draft.journeyId(), draft.ciStepId(),
            draft.ciRequestId(), draft.ciIdempotencyKey(), draft.assessmentHash(),
            draft.regressionPlanHash(), draft.selectedTestSetHash(),
            draft.ciConfigurationHash(), RegressionHashing.ciApprovalTargetHash(draft)
        );
        Instant approvedAt = assessment.createdAt().plusSeconds(1);
        EvidenceRef evidence = new EvidenceRef(
            UUID.fromString("73000000-0000-0000-0000-000000000073"),
            EvidenceKind.APPROVAL, target.targetHash(), EvidenceIntegrity.VERIFIED,
            "legacy-v384-fixture", target.targetHash(), approvedAt
        );
        ServerCiApprovalClaim claim = new ServerCiApprovalClaim(
            UUID.fromString("74000000-0000-0000-0000-000000000074"), target,
            "legacy-v384-fixture", "legacy-reviewer",
            RegressionTestFixtures.sha("legacy-approval-token"), evidence,
            approvedAt, approvedAt.plusSeconds(60)
        );
        VerifiedCiApproval verified = new VerifiedCiApproval(
            claim, "legacy-v384-verifier", approvedAt,
            RegressionHashing.ciApprovalHash(claim)
        );
        return new StoredApproval(claim, verified);
    }

    private void appendLegacyV384Receipt(
        Connection connection,
        String idempotencyKey,
        VerifiedCiReceipt receipt
    ) throws SQLException {
        RegressionJourneyCodec.Encoded encoded = new RegressionJourneyCodec(mapper).encode(receipt);
        try (PreparedStatement statement = connection.prepareStatement("""
            SELECT stored_hash, created_new
            FROM append_workspace_regression_ci_receipt(
                ?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?
            )
            """)) {
            int index = 1;
            statement.setObject(index++, receipt.receiptId());
            statement.setObject(index++, receipt.journeyId());
            statement.setObject(index++, receipt.binding().workspaceId());
            statement.setString(index++, idempotencyKey);
            statement.setString(index++, receipt.handle().provider());
            statement.setString(index++, receipt.handle().project());
            statement.setString(index++, receipt.handle().pipeline());
            statement.setString(index++, receipt.handle().externalRunId());
            statement.setInt(index++, receipt.handle().attempt());
            statement.setString(index++, receipt.binding().bindingHash());
            statement.setString(index++, receipt.binding().diffSnapshotHash());
            statement.setString(index++, receipt.binding().baseCommit());
            statement.setString(index++, receipt.binding().headCommit());
            statement.setString(index++, receipt.binding().regressionPlanHash());
            statement.setString(index++, receipt.binding().selectedTestSetHash());
            statement.setString(index++, receipt.binding().ciConfigurationHash());
            statement.setString(index++, receipt.outcome().name());
            statement.setInt(index++, receipt.exitCode());
            statement.setString(index++, receipt.resultDigest());
            statement.setString(index++, receipt.verifierId());
            statement.setTimestamp(index++, java.sql.Timestamp.from(receipt.startedAt()));
            statement.setTimestamp(index++, java.sql.Timestamp.from(receipt.finishedAt()));
            statement.setTimestamp(index++, java.sql.Timestamp.from(receipt.verifiedAt()));
            statement.setString(index++, receipt.receiptHash());
            statement.setString(index++, encoded.hash());
            statement.setString(index, encoded.json());
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                assertThat(result.getString("stored_hash").trim()).isEqualTo(receipt.receiptHash());
                assertThat(result.getBoolean("created_new")).isTrue();
            }
        }
    }

    private void assertLegacyV384ReceiptIsUntrusted(
        Connection connection,
        VerifiedCiReceipt receipt
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
            SELECT trust_state, assessment_hash, approval_target_hash, approval_hash
            FROM agent_workspace_regression_ci_receipts
            WHERE receipt_id = ?
            """)) {
            statement.setObject(1, receipt.receiptId());
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                assertThat(result.getString("trust_state")).isEqualTo("LEGACY_UNVERIFIED");
                assertThat(result.getObject("assessment_hash")).isNull();
                assertThat(result.getObject("approval_target_hash")).isNull();
                assertThat(result.getObject("approval_hash")).isNull();
            }
        }
        assertThat(count(connection, "agent_workspace_regression_trusted_ci_receipts",
            "receipt_id = '" + receipt.receiptId() + "'"))
            .isZero();
    }

    private StoredApproval approveReadyPlan(RegressionAssessment assessment) throws Exception {
        String scopeHash = RegressionTestFixtures.sha("postgres-workspace-scope");
        String configurationHash = RegressionTestFixtures.sha("postgres-ci-configuration");
        CiApprovalTarget draft = new CiApprovalTarget(
            scopeHash, assessment.workspaceId(), assessment.journeyId(), CI_STEP_ID,
            CI_REQUEST_ID, CI_KEY, assessment.assessmentHash(), assessment.plan().planHash(),
            assessment.plan().selectedTestSetHash(), configurationHash, "0".repeat(64));
        CiApprovalTarget target = new CiApprovalTarget(
            draft.scopeHash(), draft.workspaceId(), draft.journeyId(), draft.ciStepId(),
            draft.ciRequestId(), draft.ciIdempotencyKey(), draft.assessmentHash(),
            draft.regressionPlanHash(), draft.selectedTestSetHash(), draft.ciConfigurationHash(),
            RegressionHashing.ciApprovalTargetHash(draft));
        UUID pauseId;
        UUID approvalId;
        try (Connection connection = connection(); PreparedStatement statement = connection.prepareStatement("""
            SELECT pause_id, approval_id
            FROM register_workspace_regression_ci_approval(?,?,?,?,?,?,?,?,?,?)
            """)) {
            statement.setObject(1, assessment.workspaceId());
            statement.setObject(2, READY_JOURNEY);
            statement.setObject(3, CI_STEP_ID);
            statement.setObject(4, CI_REQUEST_ID);
            statement.setObject(5, assessment.journeyId());
            statement.setString(6, scopeHash);
            statement.setString(7, assessment.assessmentHash());
            statement.setString(8, configurationHash);
            statement.setString(9, target.targetHash());
            statement.setString(10, CI_KEY);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                pauseId = result.getObject("pause_id", UUID.class);
                approvalId = result.getObject("approval_id", UUID.class);
            }
        }
        try (Connection connection = connection(); PreparedStatement statement = connection.prepareStatement("""
            SELECT task_status FROM wait_workspace_regression_ci_approval(?,?,?,?)
            """)) {
            statement.setObject(1, pauseId);
            statement.setObject(2, CI_TASK_ID);
            statement.setString(3, CI_WORKER);
            statement.setLong(4, 1);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                assertThat(result.getString("task_status")).isEqualTo("WAITING_APPROVAL");
            }
        }
        UUID decisionId = UUID.fromString("72000000-0000-0000-0000-000000000072");
        try (Connection connection = connection(); PreparedStatement statement = connection.prepareStatement("""
            SELECT decision_id FROM decide_workspace_regression_ci_approval(?,?,?,?,?,?)
            """)) {
            statement.setObject(1, decisionId);
            statement.setObject(2, approvalId);
            statement.setString(3, "APPROVED");
            statement.setString(4, "independent-reviewer");
            statement.setString(5, RegressionTestFixtures.sha("approve ready plan"));
            statement.setString(6, "approve-pg-ready");
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
            }
        }
        try (Connection connection = connection(); PreparedStatement statement = connection.prepareStatement("""
            SELECT task_status FROM resume_workspace_regression_ci_after_approval(?,?)
            """)) {
            statement.setObject(1, pauseId);
            statement.setObject(2, approvalId);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                assertThat(result.getString("task_status")).isEqualTo("QUEUED");
            }
        }
        try (Connection connection = connection(); PreparedStatement statement = connection.prepareStatement("""
            SELECT request.expires_at, decision.authority_id, decision.decided_by,
                   decision.approval_token_hash, decision.evidence_id,
                   decision.evidence_content_hash, decision.evidence_source,
                   decision.decided_at, decision.verifier_id, decision.verified_at,
                   decision.approval_hash
            FROM agent_workspace_regression_ci_approval_requests request
            JOIN agent_workspace_regression_ci_approval_decisions decision
              ON decision.approval_id = request.approval_id
            WHERE request.approval_id = ?
            """)) {
            statement.setObject(1, approvalId);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                Instant decidedAt = result.getTimestamp("decided_at").toInstant();
                EvidenceRef evidence = new EvidenceRef(
                    result.getObject("evidence_id", UUID.class), EvidenceKind.APPROVAL,
                    result.getString("evidence_content_hash"), EvidenceIntegrity.VERIFIED,
                    result.getString("evidence_source"), approvalId.toString(), decidedAt);
                ServerCiApprovalClaim claim = new ServerCiApprovalClaim(
                    approvalId, target, result.getString("authority_id"),
                    result.getString("decided_by"), result.getString("approval_token_hash"),
                    evidence, decidedAt, result.getTimestamp("expires_at").toInstant());
                VerifiedCiApproval verified = new VerifiedCiApproval(
                    claim, result.getString("verifier_id"),
                    result.getTimestamp("verified_at").toInstant(),
                    result.getString("approval_hash"));
                assertThat(RegressionHashing.ciApprovalHash(claim)).isEqualTo(verified.approvalHash());
                return new StoredApproval(claim, verified);
            }
        }
    }

    private RegressionAssessment withAssessmentIdentity(
        RegressionAssessment source,
        UUID journeyId,
        String idempotencyKey
    ) {
        RegressionAssessment unhashed = new RegressionAssessment(
            journeyId, source.workspaceId(), idempotencyKey, source.diff(), source.impact(),
            source.affectedTests(), source.plan(), source.evaluation(), source.createdAt(),
            "0".repeat(64)
        );
        return new RegressionAssessment(
            unhashed.journeyId(), unhashed.workspaceId(), unhashed.idempotencyKey(),
            unhashed.diff(), unhashed.impact(), unhashed.affectedTests(), unhashed.plan(),
            unhashed.evaluation(), unhashed.createdAt(), RegressionHashing.assessmentHash(unhashed)
        );
    }

    private VerifiedCiReceipt withReceiptIdentity(
        VerifiedCiReceipt source,
        UUID receiptId,
        String externalRunId
    ) {
        CiRunHandle handle = new CiRunHandle(
            source.handle().provider(), source.handle().project(), source.handle().pipeline(),
            externalRunId, source.handle().attempt(), source.handle().requestBindingHash(),
            source.handle().acceptedAt()
        );
        return hashedReceipt(source, receiptId, handle, source.binding());
    }

    private VerifiedCiReceipt withPlanBinding(
        VerifiedCiReceipt source,
        UUID receiptId,
        String externalRunId,
        String planHash
    ) {
        CiRunBinding draft = new CiRunBinding(
            source.binding().workspaceId(), source.binding().diffSnapshotHash(),
            source.binding().baseCommit(), source.binding().headCommit(),
            source.binding().assessmentHash(), planHash, source.binding().selectedTestSetHash(),
            source.binding().approvalTargetHash(), source.binding().approvalHash(),
            source.binding().ciConfigurationHash(), "0".repeat(64)
        );
        CiRunBinding binding = new CiRunBinding(
            draft.workspaceId(), draft.diffSnapshotHash(), draft.baseCommit(), draft.headCommit(),
            draft.assessmentHash(), draft.regressionPlanHash(), draft.selectedTestSetHash(),
            draft.approvalTargetHash(), draft.approvalHash(), draft.ciConfigurationHash(),
            RegressionHashing.ciBindingHash(draft)
        );
        CiRunHandle handle = new CiRunHandle(
            source.handle().provider(), source.handle().project(), source.handle().pipeline(),
            externalRunId, source.handle().attempt(), binding.bindingHash(),
            source.handle().acceptedAt()
        );
        return hashedReceipt(source, receiptId, handle, binding);
    }

    private VerifiedCiReceipt hashedReceipt(
        VerifiedCiReceipt source,
        UUID receiptId,
        CiRunHandle handle,
        CiRunBinding binding
    ) {
        VerifiedCiReceipt draft = new VerifiedCiReceipt(
            receiptId, source.journeyId(), handle, binding, source.executedTestIds(),
            source.outcome(), source.exitCode(), source.resultDigest(), source.evidence(),
            source.verifierId(), source.startedAt(), source.finishedAt(), source.verifiedAt(),
            "0".repeat(64)
        );
        VerifiedCiReceipt result = new VerifiedCiReceipt(
            draft.receiptId(), draft.journeyId(), draft.handle(), draft.binding(),
            draft.executedTestIds(), draft.outcome(), draft.exitCode(), draft.resultDigest(),
            draft.evidence(), draft.verifierId(), draft.startedAt(), draft.finishedAt(),
            draft.verifiedAt(), RegressionHashing.ciReceiptHash(draft)
        );
        RegressionIntegrity.requireCiReceipt(result);
        return result;
    }

    private void assertAssessmentRows(
        Connection connection,
        RegressionAssessment ready,
        RegressionAssessment notEvaluated
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
            SELECT plan_status, evaluation_status, recall_basis_points, precision_basis_points,
                   document_hash = encode(digest(convert_to(assessment_json, 'UTF8'), 'sha256'), 'hex')
            FROM agent_workspace_regression_assessments
            WHERE journey_id = ?
            """)) {
            statement.setObject(1, ready.journeyId());
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                assertThat(result.getString(1)).isEqualTo("READY");
                assertThat(result.getString(2)).isEqualTo("PASSED");
                assertThat(result.getInt(3)).isEqualTo(10_000);
                assertThat(result.getInt(4)).isEqualTo(10_000);
                assertThat(result.getBoolean(5)).isTrue();
            }
            statement.setObject(1, notEvaluated.journeyId());
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                assertThat(result.getString(1)).isEqualTo("NOT_EVALUATED");
                assertThat(result.getString(2)).isEqualTo("NOT_EVALUATED");
                assertThat(result.getObject(3)).isNull();
                assertThat(result.getObject(4)).isNull();
                assertThat(result.getBoolean(5)).isTrue();
            }
        }
    }

    private void assertReceiptRow(Connection connection, VerifiedCiReceipt receipt) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
            SELECT request_binding_hash, plan_hash, selected_test_set_hash,
                   assessment_hash, approval_target_hash, approval_hash,
                   document_hash = encode(digest(convert_to(receipt_json, 'UTF8'), 'sha256'), 'hex'),
                   trust_state
            FROM agent_workspace_regression_ci_receipts
            WHERE receipt_id = ?
            """)) {
            statement.setObject(1, receipt.receiptId());
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                assertThat(result.getString(1).trim()).isEqualTo(receipt.binding().bindingHash());
                assertThat(result.getString(2).trim()).isEqualTo(receipt.binding().regressionPlanHash());
                assertThat(result.getString(3).trim()).isEqualTo(receipt.binding().selectedTestSetHash());
                assertThat(result.getString(4).trim()).isEqualTo(receipt.binding().assessmentHash());
                assertThat(result.getString(5).trim()).isEqualTo(receipt.binding().approvalTargetHash());
                assertThat(result.getString(6).trim()).isEqualTo(receipt.binding().approvalHash());
                assertThat(result.getBoolean(7)).isTrue();
                assertThat(result.getString(8)).isEqualTo("VERIFIED");
            }
        }
    }

    private void assertAssessmentDatabaseGuards(
        Connection connection,
        RegressionAssessment source
    ) throws Exception {
        String stored = text(connection,
            "SELECT assessment_json FROM agent_workspace_regression_assessments WHERE journey_id = '"
                + source.journeyId() + "'");

        UUID missingFieldJourney = UUID.fromString("24000000-0000-0000-0000-000000000024");
        String missingFieldHash = RegressionTestFixtures.sha("missing-assessment-field");
        ObjectNode missingField = boundAssessmentJson(
            stored, missingFieldJourney, "pg:j2:direct-missing", missingFieldHash
        );
        ((ObjectNode) missingField.path("diff")).remove("repositoryId");
        String missingFieldJson = mapper.writeValueAsString(missingField);
        assertSqlState(() -> insertAssessmentCopy(
            connection, source.journeyId(), missingFieldJourney, "pg:j2:direct-missing",
            missingFieldHash, RegressionTestFixtures.sha(missingFieldJson), missingFieldJson
        ), "23514");

        UUID wrongHashJourney = UUID.fromString("25000000-0000-0000-0000-000000000025");
        String wrongHashAssessment = RegressionTestFixtures.sha("wrong-document-hash-assessment");
        String validJson = mapper.writeValueAsString(boundAssessmentJson(
            stored, wrongHashJourney, "pg:j2:direct-wrong-hash", wrongHashAssessment
        ));
        assertSqlState(() -> insertAssessmentCopy(
            connection, source.journeyId(), wrongHashJourney, "pg:j2:direct-wrong-hash",
            wrongHashAssessment, RegressionTestFixtures.sha("not-the-document"), validJson
        ), "23514");

        UUID malformedJourney = UUID.fromString("26000000-0000-0000-0000-000000000026");
        assertSqlState(() -> insertAssessmentCopy(
            connection, source.journeyId(), malformedJourney, "pg:j2:direct-malformed",
            RegressionTestFixtures.sha("malformed-assessment"), RegressionTestFixtures.sha("{"), "{"
        ), "22P02");

        assertSqlState(() -> execute(connection, """
            UPDATE agent_workspace_regression_assessments
            SET plan_status = 'NOT_EVALUATED'
            WHERE journey_id = '%s'
            """.formatted(source.journeyId())), "23514");
        assertSqlState(() -> execute(connection, """
            DELETE FROM agent_workspace_regression_assessments
            WHERE journey_id = '%s'
            """.formatted(source.journeyId())), "23514");
    }

    private void assertReceiptDatabaseGuards(
        Connection connection,
        VerifiedCiReceipt source
    ) throws Exception {
        String stored = text(connection,
            "SELECT receipt_json FROM agent_workspace_regression_ci_receipts WHERE receipt_id = '"
                + source.receiptId() + "'");

        UUID missingFieldId = UUID.fromString("84000000-0000-0000-0000-000000000084");
        String missingFieldHash = RegressionTestFixtures.sha("missing-receipt-field");
        ObjectNode missingField = boundReceiptJson(
            stored, missingFieldId, source.journeyId(), "run-1004", missingFieldHash
        );
        missingField.remove("resultDigest");
        String missingFieldJson = mapper.writeValueAsString(missingField);
        assertSqlState(() -> insertReceiptCopy(
            connection, source.receiptId(), missingFieldId, source.journeyId(),
            "pg:j2:ci-missing", "run-1004", missingFieldHash,
            RegressionTestFixtures.sha(missingFieldJson), missingFieldJson
        ), "42501");

        UUID duplicateRunId = UUID.fromString("85000000-0000-0000-0000-000000000085");
        String duplicateRunHash = RegressionTestFixtures.sha("duplicate-external-run");
        String duplicateRunJson = mapper.writeValueAsString(boundReceiptJson(
            stored, duplicateRunId, source.journeyId(), source.handle().externalRunId(), duplicateRunHash
        ));
        assertSqlState(() -> insertReceiptCopy(
            connection, source.receiptId(), duplicateRunId, source.journeyId(),
            "pg:j2:ci-duplicate-run", source.handle().externalRunId(), duplicateRunHash,
            RegressionTestFixtures.sha(duplicateRunJson), duplicateRunJson
        ), "42501");

        UUID missingJourney = UUID.fromString("27000000-0000-0000-0000-000000000027");
        UUID foreignKeyReceipt = UUID.fromString("86000000-0000-0000-0000-000000000086");
        String foreignKeyHash = RegressionTestFixtures.sha("missing-journey-receipt");
        String foreignKeyJson = mapper.writeValueAsString(boundReceiptJson(
            stored, foreignKeyReceipt, missingJourney, "run-1005", foreignKeyHash
        ));
        assertSqlState(() -> insertReceiptCopy(
            connection, source.receiptId(), foreignKeyReceipt, missingJourney,
            "pg:j2:ci-missing-journey", "run-1005", foreignKeyHash,
            RegressionTestFixtures.sha(foreignKeyJson), foreignKeyJson
        ), "42501");

        assertSqlState(() -> execute(connection, """
            UPDATE agent_workspace_regression_ci_receipts
            SET outcome = 'FAILED'
            WHERE receipt_id = '%s'
            """.formatted(source.receiptId())), "23514");
        assertSqlState(() -> execute(connection, """
            DELETE FROM agent_workspace_regression_ci_receipts
            WHERE receipt_id = '%s'
            """.formatted(source.receiptId())), "23514");
        assertSqlState(() -> execute(connection,
            "TRUNCATE TABLE agent_workspace_regression_ci_receipts"), "23514");
    }

    private void assertApprovalTamperFailsClosed(
        Connection connection,
        PostgresRegressionJourneyRepository repository,
        RegressionAssessment assessment,
        VerifiedCiReceipt receipt
    ) throws SQLException {
        String approvalHash = receipt.binding().approvalHash();
        execute(connection, "ALTER TABLE agent_workspace_regression_ci_approval_decisions "
            + "DISABLE TRIGGER trg_j2_ci_approval_append_only");
        try {
            execute(connection, """
                UPDATE agent_workspace_regression_ci_approval_decisions
                SET decided_by = 'tampered-reviewer'
                WHERE approval_hash = '%s'
                """.formatted(approvalHash));
            assertThatThrownBy(() -> repository.appendCiReceipt(
                assessment.journeyId(), "pg:j2:ci", receipt
            ).block()).hasMessageContaining(
                "CI receipt is not bound to the current exact approved J2 target"
            );
            assertThat(count(connection, "agent_workspace_regression_trusted_ci_receipts",
                "receipt_id = '" + receipt.receiptId() + "'"))
                .isZero();
            execute(connection, """
                UPDATE agent_workspace_regression_ci_approval_decisions
                SET decided_by = 'independent-reviewer'
                WHERE approval_hash = '%s'
                """.formatted(approvalHash));
        } finally {
            execute(connection, "ALTER TABLE agent_workspace_regression_ci_approval_decisions "
                + "ENABLE TRIGGER trg_j2_ci_approval_append_only");
        }
        assertThat(count(connection, "agent_workspace_regression_trusted_ci_receipts",
            "receipt_id = '" + receipt.receiptId() + "'"))
            .isEqualTo(1);
    }

    private ObjectNode boundAssessmentJson(
        String stored,
        UUID journeyId,
        String idempotencyKey,
        String assessmentHash
    ) throws IOException {
        ObjectNode json = (ObjectNode) mapper.readTree(stored);
        json.put("journeyId", journeyId.toString());
        json.put("idempotencyKey", idempotencyKey);
        json.put("assessmentHash", assessmentHash);
        return json;
    }

    private ObjectNode boundReceiptJson(
        String stored,
        UUID receiptId,
        UUID journeyId,
        String externalRunId,
        String receiptHash
    ) throws IOException {
        ObjectNode json = (ObjectNode) mapper.readTree(stored);
        json.put("receiptId", receiptId.toString());
        json.put("journeyId", journeyId.toString());
        json.put("receiptHash", receiptHash);
        ((ObjectNode) json.path("handle")).put("externalRunId", externalRunId);
        return json;
    }

    private void insertAssessmentCopy(
        Connection connection,
        UUID sourceJourney,
        UUID journeyId,
        String idempotencyKey,
        String assessmentHash,
        String documentHash,
        String json
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
            INSERT INTO agent_workspace_regression_assessments(
                journey_id, workspace_id, idempotency_key, repository_id,
                base_ref, base_commit, head_ref, head_commit,
                diff_snapshot_hash, diff_hash, impact_hash, affected_test_set_hash,
                plan_status, plan_hash, selected_test_set_hash, evaluation_status,
                recall_basis_points, precision_basis_points,
                target_recall_basis_points, target_precision_basis_points,
                assessment_hash, document_hash, assessment_json, observed_at, created_at
            )
            SELECT ?, workspace_id, ?, repository_id,
                   base_ref, base_commit, head_ref, head_commit,
                   diff_snapshot_hash, diff_hash, impact_hash, affected_test_set_hash,
                   plan_status, plan_hash, selected_test_set_hash, evaluation_status,
                   recall_basis_points, precision_basis_points,
                   target_recall_basis_points, target_precision_basis_points,
                   ?, ?, ?, observed_at, created_at
            FROM agent_workspace_regression_assessments WHERE journey_id = ?
            """)) {
            statement.setObject(1, journeyId);
            statement.setString(2, idempotencyKey);
            statement.setString(3, assessmentHash);
            statement.setString(4, documentHash);
            statement.setString(5, json);
            statement.setObject(6, sourceJourney);
            statement.executeUpdate();
        }
    }

    private void insertReceiptCopy(
        Connection connection,
        UUID sourceReceipt,
        UUID receiptId,
        UUID journeyId,
        String idempotencyKey,
        String externalRunId,
        String receiptHash,
        String documentHash,
        String json
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
            INSERT INTO agent_workspace_regression_ci_receipts(
                receipt_id, journey_id, workspace_id, idempotency_key,
                provider, ci_project, pipeline, external_run_id, attempt,
                 request_binding_hash, diff_snapshot_hash, base_commit, head_commit,
                 plan_hash, selected_test_set_hash, ci_configuration_hash,
                 assessment_hash, approval_target_hash, approval_hash,
                 outcome, exit_code, result_digest, verifier_id,
                started_at, finished_at, verified_at,
                receipt_hash, document_hash, receipt_json
            )
            SELECT ?, ?, workspace_id, ?,
                   provider, ci_project, pipeline, ?, attempt,
                 request_binding_hash, diff_snapshot_hash, base_commit, head_commit,
                 plan_hash, selected_test_set_hash, ci_configuration_hash,
                 assessment_hash, approval_target_hash, approval_hash,
                 outcome, exit_code, result_digest, verifier_id,
                   started_at, finished_at, verified_at,
                   ?, ?, ?
            FROM agent_workspace_regression_ci_receipts WHERE receipt_id = ?
            """)) {
            statement.setObject(1, receiptId);
            statement.setObject(2, journeyId);
            statement.setString(3, idempotencyKey);
            statement.setString(4, externalRunId);
            statement.setString(5, receiptHash);
            statement.setString(6, documentHash);
            statement.setString(7, json);
            statement.setObject(8, sourceReceipt);
            statement.executeUpdate();
        }
    }

    private PostgresRegressionJourneyRepository repository() {
        String url = "r2dbc:postgresql://" + postgres.getUsername() + ":" + postgres.getPassword()
            + "@" + postgres.getHost() + ":" + postgres.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT)
            + "/" + postgres.getDatabaseName();
        return new PostgresRegressionJourneyRepository(
            DatabaseClient.create(ConnectionFactories.get(url)), mapper
        );
    }

    private Connection connection() throws SQLException {
        return DriverManager.getConnection(
            postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()
        );
    }

    private void apply(Connection connection, String migration) throws IOException, SQLException {
        try (var stream = getClass().getResourceAsStream("/db/migration/" + migration)) {
            if (stream == null) {
                throw new IOException("Не найдена миграция " + migration);
            }
            execute(connection, new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    private void seedWorkspace(Connection connection) throws SQLException {
        try (PreparedStatement board = connection.prepareStatement(
            "INSERT INTO agent_runtime_task_boards(id, name) VALUES (?, 'J2 PostgreSQL')"
        )) {
            board.setObject(1, BOARD_ID);
            board.executeUpdate();
        }
        try (PreparedStatement task = connection.prepareStatement("""
            INSERT INTO agent_runtime_tasks(
                id, board_id, status, assigned_agent, capability_profile, input_payload,
                failure_count, claim_version, created_at, updated_at
            ) VALUES
                (?, ?, 'RUNNING', 'workspace', 'AGENT', '{}', 0, 1, now(), now()),
                (?, ?, 'SUCCEEDED', 'plan', 'AGENT', '{}', 0, 1, now(), now()),
                (?, ?, 'RUNNING', 'ci', 'CI_CD', '{}', 0, 1, now(), now())
            """
        )) {
            task.setObject(1, WORKSPACE_TASK_ID);
            task.setObject(2, BOARD_ID);
            task.setObject(3, PLAN_TASK_ID);
            task.setObject(4, BOARD_ID);
            task.setObject(5, CI_TASK_ID);
            task.setObject(6, BOARD_ID);
            task.executeUpdate();
        }
        try (PreparedStatement workspace = connection.prepareStatement("""
            INSERT INTO agent_task_workspaces(
                id, task_board_id, task_id, status, repo_root, worktree_path,
                base_ref, branch_name, runtime_mode_id, runtime_mode_fingerprint,
                runtime_profile_status, runtime_profile_json
            ) VALUES (?, ?, ?, 'READY', '/repo', '/repo/j2', 'main', 'local-operator/j2',
                      'safe', 'fingerprint', 'READY', '{}')
            """)) {
            workspace.setObject(1, RegressionTestFixtures.WORKSPACE_ID);
            workspace.setObject(2, BOARD_ID);
            workspace.setObject(3, WORKSPACE_TASK_ID);
            workspace.executeUpdate();
        }
        execute(connection, """
            INSERT INTO agent_task_workspace_runs(
                id, workspace_id, board_id, route_id, route_journey, route_schema_version,
                route_definition_id, route_definition_version, route_definition_hash,
                route_snapshot_hash, route_snapshot_json, runtime_mode_id, runtime_mode_fingerprint,
                runtime_profile_hash, runtime_profile_json, idempotency_key, plan_hash, plan_json,
                tenant_id, project_id, session_id, created_by
            ) VALUES ('%s','%s','%s',gen_random_uuid(),'J2_IMPACT_REGRESSION',1,
                'workspace.j2.impact-regression',1,repeat('a',64),repeat('b',64),'{}',
                'AGENT_DEFAULT','fp',repeat('c',64),'{}','run-ready',repeat('d',64),'{}',
                'tenant',gen_random_uuid(),gen_random_uuid(),'run-creator')
            """.formatted(READY_JOURNEY, RegressionTestFixtures.WORKSPACE_ID, BOARD_ID));
        execute(connection, """
            INSERT INTO agent_task_workspace_run_steps(
                id,run_id,step_key,queue_task_id,capability_id,capability_version,
                capability_type,assigned_agent,capability_profile,input_payload_json,input_hash
            ) VALUES
                ('%s','%s','regression-plan','%s','qa.regression.plan','1','SYSTEM_AGENT',
                    'plan','AGENT','{}',repeat('e',64)),
                ('%s','%s','ci-run','%s','qa.ci.run','1','PIPELINE',
                    'ci','CI_CD','{}',repeat('f',64))
            """.formatted(PLAN_STEP_ID, READY_JOURNEY, PLAN_TASK_ID,
                CI_STEP_ID, READY_JOURNEY, CI_TASK_ID));
        execute(connection, """
            INSERT INTO agent_task_workspace_run_step_dependencies(run_id,step_id,depends_on_step_id)
            VALUES ('%s','%s','%s')
            """.formatted(READY_JOURNEY, CI_STEP_ID, PLAN_STEP_ID));
        execute(connection, """
            INSERT INTO agent_task_workspace_step_receipts(
                receipt_id,run_id,step_id,task_id,board_id,worker_id,fencing_token,
                capability_id,capability_version,input_hash,output_hash,outcome,exit_code,
                artifacts_json,verifier_id,verification_evidence_hash,verified_at,
                receipt_digest,receipt_json
            ) VALUES (gen_random_uuid(),'%s','%s','%s','%s','plan-worker',1,
                'qa.regression.plan','1',repeat('1',64),repeat('2',64),'SUCCEEDED',0,
                '[]','plan-verifier',repeat('3',64),now(),repeat('4',64),'{}')
            """.formatted(READY_JOURNEY, PLAN_STEP_ID, PLAN_TASK_ID, BOARD_ID));
        execute(connection, """
            INSERT INTO agent_runtime_task_leases(
                task_id,worker_id,claimed_at,heartbeat_at,expires_at,fencing_token
            ) VALUES ('%s','%s',now(),now(),now()+interval '10 minutes',1)
            """.formatted(CI_TASK_ID, CI_WORKER));
    }

    private String text(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getString(1);
        }
    }

    private long count(Connection connection, String table, String where) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(
                 "SELECT COUNT(*) FROM " + table + " WHERE " + where
             )) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private void assertSqlState(SqlAction action, String expected) {
        assertThatThrownBy(action::run)
            .isInstanceOf(SQLException.class)
            .extracting(error -> ((SQLException) error).getSQLState())
            .isEqualTo(expected);
    }

    @FunctionalInterface
    private interface SqlAction {
        void run() throws Exception;
    }

    private record StoredApproval(
        ServerCiApprovalClaim claim,
        VerifiedCiApproval verified
    ) {
    }
}
