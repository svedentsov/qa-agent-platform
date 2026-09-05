package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers(disabledWithoutDocker = true)
class J2CiApprovalPostgresTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("j2_ci_approval")
            .withUsername("qa")
            .withPassword("qa");

    private static final String SCOPE_HASH = "1".repeat(64);
    private static final String PLAN_HASH = "3".repeat(64);
    private static final String SELECTED_HASH = "4".repeat(64);
    private static final String CONFIG_HASH = "5".repeat(64);
    private static final String DIFF_SNAPSHOT_HASH = "6".repeat(64);
    private static final String DIFF_HASH = "7".repeat(64);
    private static final String IMPACT_HASH = "8".repeat(64);
    private static final String AFFECTED_HASH = "9".repeat(64);
    private static final String BASE_COMMIT = "a".repeat(40);
    private static final String HEAD_COMMIT = "b".repeat(40);
    private static final String CREATOR = "run-creator";
    private static final String WORKER = "ci-worker";
    private static final ObjectMapper MAPPER = new ObjectMapper().findAndRegisterModules();

    @Test
    void exactApprovalIsReplaySafeIndependentExpiringAndRequiredByCiReceipt() throws Exception {
        migrate();

        Fixture approved = seedFixture("approved");
        List<Registration> registrations = concurrently(8, () -> register(approved, approved.targetHash()));
        assertThat(registrations).extracting(Registration::pauseId).containsOnly(registrations.getFirst().pauseId());
        assertThat(registrations).extracting(Registration::approvalId).containsOnly(registrations.getFirst().approvalId());
        assertThat(registrations.stream().filter(Registration::createdNew).count()).isEqualTo(1);
        Registration registration = registrations.getFirst();
        assertThat(text("SELECT workspace_regression_ci_approval_target_hash('" + SCOPE_HASH + "','"
                + approved.workspaceId() + "','" + approved.runId() + "','" + approved.ciStepId()
                + "','" + approved.ciRequestId() + "','" + approved.ciKey() + "','" + approved.assessmentHash()
                + "','" + PLAN_HASH + "','" + SELECTED_HASH + "','" + CONFIG_HASH + "')"))
                .isEqualTo(approved.targetHash());

        UUID decisionId = UUID.randomUUID();
        assertSqlState(() -> decide(registration.approvalId(), decisionId,
                "APPROVED", "reviewer-a", "approve-key"), "55000");
        WaitResult pending = waitForApproval(approved, registration.pauseId());
        assertThat(pending.taskStatus()).isEqualTo("WAITING_APPROVAL");
        assertThat(pending.approvalState()).isEqualTo("PENDING");
        List<Decision> decisions = concurrently(8,
                () -> decide(registration.approvalId(), decisionId, "APPROVED", "reviewer-a", "approve-key"));
        assertThat(decisions).extracting(Decision::approvalHash).containsOnly(decisions.getFirst().approvalHash());
        assertThat(decisions.stream().filter(Decision::createdNew).count()).isEqualTo(1);
        Decision decision = decisions.getFirst();
        assertClaimCompatibleWithJava(approved, registration, decision);
        assertSqlState(() -> decide(registration.approvalId(), decisionId, "REJECTED",
                "reviewer-a", "approve-key"), "23505");

        WaitResult waiting = waitForApproval(approved, registration.pauseId());
        assertThat(waiting.taskStatus()).isEqualTo("WAITING_APPROVAL");
        assertThat(waiting.approvalState()).isEqualTo("APPROVED");
        assertThat(waitForApproval(approved, registration.pauseId())).isEqualTo(waiting);
        assertSqlState(() -> execute("UPDATE agent_runtime_tasks SET status='QUEUED' WHERE id='"
                + approved.ciTaskId() + "'"), "42501");
        List<Resume> resumes = concurrently(10,
                () -> resume(registration.pauseId(), registration.approvalId()));
        assertThat(resumes).extracting(Resume::taskStatus).containsOnly("QUEUED");
        assertThat(resumes.stream().filter(Resume::createdNew).count()).isEqualTo(1);
        assertThat(count("agent_workspace_regression_ci_resume_events")).isEqualTo(1);
        Decision approvedReplay = decide(registration.approvalId(), decisionId,
                "APPROVED", "reviewer-a", "approve-key");
        assertThat(approvedReplay.createdNew()).isFalse();
        assertThat(approvedReplay.approvalHash()).isEqualTo(decision.approvalHash());

        appendReceipt(approved, decision, false);
        appendReceipt(approved, decision, true);
        assertThat(count("agent_workspace_regression_ci_receipts")).isEqualTo(1);
        assertSqlState(() -> appendReceipt(approved,
                new Decision(decision.decisionId(), decision.approvalId(), decision.decision(),
                        "f".repeat(64), decision.targetHash(), decision.decidedAt(), decision.expiresAt(), false),
                false), "23505");

        Fixture rejected = seedFixture("rejected");
        assertSqlState(() -> register(rejected, "f".repeat(64)), "23514");
        Registration rejectedRegistration = register(rejected, rejected.targetHash());
        assertSqlState(() -> decide(rejectedRegistration.approvalId(), UUID.randomUUID(),
                "APPROVED", CREATOR, "self-key"), "42501");
        WaitResult rejectedPending = waitForApproval(rejected, rejectedRegistration.pauseId());
        assertThat(rejectedPending.approvalState()).isEqualTo("PENDING");
        Decision rejectedDecision = decide(rejectedRegistration.approvalId(), UUID.randomUUID(),
                "REJECTED", "reviewer-b", "reject-key");
        assertThat(rejectedDecision.decision()).isEqualTo("REJECTED");
        assertThat(text("SELECT status FROM agent_runtime_tasks WHERE id='" + rejected.ciTaskId() + "'"))
                .isEqualTo("QUEUED");
        assertThat(number("SELECT count(*) FROM agent_runtime_task_leases WHERE task_id='"
                + rejected.ciTaskId() + "'" )).isZero();

        Fixture expiring = seedFixture("expiring");
        Registration expiredRegistration = register(expiring, expiring.targetHash());
        expireRequest(expiredRegistration.approvalId());
        assertSqlState(() -> waitForApproval(expiring, expiredRegistration.pauseId()), "42501");
        assertSqlState(() -> decide(expiredRegistration.approvalId(), UUID.randomUUID(),
                "APPROVED", "reviewer-c", "expired-key"), "42501");
        List<Renewal> renewals = concurrently(8,
                () -> renew(expiredRegistration.pauseId(), "renew-expiring"));
        assertThat(renewals).extracting(Renewal::approvalId).containsOnly(renewals.getFirst().approvalId());
        assertThat(renewals.stream().filter(Renewal::createdNew).count()).isEqualTo(1);
        assertThat(renewals.getFirst().expiresAt()).isAfter(Instant.now().plus(19, ChronoUnit.MINUTES));

        for (String table : List.of(
                "agent_workspace_regression_ci_approval_pauses",
                "agent_workspace_regression_ci_approval_requests",
                "agent_workspace_regression_ci_approval_decisions",
                "agent_workspace_regression_ci_pause_approval_links",
                "agent_workspace_regression_ci_resume_events")) {
            assertSqlState(() -> execute("UPDATE " + table + " SET " + firstColumn(table)
                    + "=" + firstColumn(table)), "23514");
            assertSqlState(() -> execute("DELETE FROM " + table), "23514");
        }
    }

    private void assertClaimCompatibleWithJava(
            Fixture fixture, Registration registration, Decision decision
    ) throws SQLException {
        try (Connection connection = connection(); PreparedStatement statement = connection.prepareStatement("""
                SELECT request.request_hash, item.authority_id, item.decided_by, item.evidence_id,
                       item.evidence_content_hash, item.evidence_source, item.verifier_id,
                       item.verified_at, item.approval_hash
                FROM agent_workspace_regression_ci_approval_decisions item
                JOIN agent_workspace_regression_ci_approval_requests request
                  ON request.approval_id=item.approval_id
                WHERE item.decision_id=?
                """)) {
            statement.setObject(1, decision.decisionId());
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                assertThat(result.getString("evidence_content_hash")).isEqualTo(fixture.targetHash());
                CiApprovalTarget target = target(fixture);
                EvidenceRef evidence = new EvidenceRef(
                        result.getObject("evidence_id", UUID.class), EvidenceKind.APPROVAL,
                        result.getString("evidence_content_hash"), EvidenceIntegrity.VERIFIED,
                        result.getString("evidence_source"), registration.approvalId().toString(),
                        decision.decidedAt());
                ServerCiApprovalClaim claim = new ServerCiApprovalClaim(
                        registration.approvalId(), target, result.getString("authority_id"),
                        result.getString("decided_by"), result.getString("request_hash"), evidence,
                        decision.decidedAt(), decision.expiresAt());
                assertThat(RegressionHashing.ciApprovalHash(claim)).isEqualTo(result.getString("approval_hash"));
                assertThat(result.getString("verifier_id")).isEqualTo("postgres-j2-ci-approval-verifier-v1");
            }
        }
    }

    private Fixture seedFixture(String suffix) throws Exception {
        UUID board = UUID.randomUUID();
        UUID workspace = UUID.randomUUID();
        UUID run = UUID.randomUUID();
        UUID planStep = UUID.randomUUID();
        UUID ciStep = UUID.randomUUID();
        UUID planTask = UUID.randomUUID();
        UUID ciTask = UUID.randomUUID();
        UUID ciRequest = UUID.randomUUID();
        String ciKey = "j2-ci-" + suffix;
        String assessmentHash = sha256("assessment:" + suffix);
        Instant createdAt = Instant.now().minusSeconds(30).truncatedTo(ChronoUnit.MICROS);
        execute("INSERT INTO agent_runtime_task_boards(id,name) VALUES ('" + board + "','" + suffix + "')");
        execute("""
                INSERT INTO agent_task_workspaces(
                    id,task_board_id,task_title,status,repo_root,worktree_path,base_ref,branch_name,
                    runtime_mode_id,runtime_mode_fingerprint,runtime_profile_status,runtime_profile_json,
                    created_by,cleanup_required,warnings_json
                ) VALUES ('%s','%s','J2','READY','/repo','/work','main','local-operator/j2',
                    'AGENT_DEFAULT','fp','FROZEN','{}','%s',false,'[]')
                """.formatted(workspace, board, CREATOR));
        execute("""
                INSERT INTO agent_runtime_tasks(
                    id,board_id,status,assigned_agent,capability_profile,input_payload,
                    failure_count,claim_version,created_at,updated_at
                ) VALUES
                ('%s','%s','SUCCEEDED','plan','AGENT','{}',0,1,now(),now()),
                ('%s','%s','RUNNING','ci','CI_CD','{}',0,1,now(),now())
                """.formatted(planTask, board, ciTask, board));
        execute("""
                INSERT INTO agent_task_workspace_runs(
                    id,workspace_id,board_id,route_id,route_journey,route_schema_version,
                    route_definition_id,route_definition_version,route_definition_hash,
                    route_snapshot_hash,route_snapshot_json,runtime_mode_id,runtime_mode_fingerprint,
                    runtime_profile_hash,runtime_profile_json,idempotency_key,plan_hash,plan_json,
                    tenant_id,project_id,session_id,created_by
                ) VALUES ('%s','%s','%s',gen_random_uuid(),'J2_IMPACT_REGRESSION',1,
                    'workspace.j2.impact-regression',1,repeat('a',64),repeat('b',64),'{}',
                    'AGENT_DEFAULT','fp',repeat('c',64),'{}','run-%s',repeat('d',64),'{}',
                    'tenant',gen_random_uuid(),gen_random_uuid(),'%s')
                """.formatted(run, workspace, board, suffix, CREATOR));
        execute("""
                INSERT INTO agent_task_workspace_run_steps(
                    id,run_id,step_key,queue_task_id,capability_id,capability_version,
                    capability_type,assigned_agent,capability_profile,input_payload_json,input_hash
                ) VALUES
                ('%s','%s','regression-plan','%s','qa.regression.plan','1','SYSTEM_AGENT',
                    'plan','AGENT','{}',repeat('e',64)),
                ('%s','%s','ci-run','%s','qa.ci.run','1','PIPELINE',
                    'ci','CI_CD','{}',repeat('f',64))
                """.formatted(planStep, run, planTask, ciStep, run, ciTask));
        execute("INSERT INTO agent_task_workspace_run_step_dependencies(run_id,step_id,depends_on_step_id) "
                + "VALUES ('" + run + "','" + ciStep + "','" + planStep + "')");
        execute("""
                INSERT INTO agent_task_workspace_step_receipts(
                    receipt_id,run_id,step_id,task_id,board_id,worker_id,fencing_token,
                    capability_id,capability_version,input_hash,output_hash,outcome,exit_code,
                    artifacts_json,verifier_id,verification_evidence_hash,verified_at,
                    receipt_digest,receipt_json
                ) VALUES (gen_random_uuid(),'%s','%s','%s','%s','plan-worker',1,
                    'qa.regression.plan','1',repeat('1',64),repeat('2',64),'SUCCEEDED',0,
                    '[]','plan-verifier',repeat('3',64),now(),repeat('4',64),'{}')
                """.formatted(run, planStep, planTask, board));
        execute("""
                INSERT INTO agent_runtime_task_leases(
                    task_id,worker_id,claimed_at,heartbeat_at,expires_at,fencing_token
                ) VALUES ('%s','%s',now(),now(),now()+interval '10 minutes',1)
                """.formatted(ciTask, WORKER));
        insertAssessment(run, workspace, createdAt, suffix, assessmentHash);
        Fixture unhashed = new Fixture(board, workspace, run, planStep, ciStep, planTask, ciTask,
                ciRequest, ciKey, createdAt, assessmentHash, "0".repeat(64));
        return new Fixture(board, workspace, run, planStep, ciStep, planTask, ciTask,
                ciRequest, ciKey, createdAt, assessmentHash,
                RegressionHashing.ciApprovalTargetHash(target(unhashed)));
    }

    private CiApprovalTarget target(Fixture fixture) {
        return new CiApprovalTarget(SCOPE_HASH, fixture.workspaceId(), fixture.runId(), fixture.ciStepId(),
                fixture.ciRequestId(), fixture.ciKey(), fixture.assessmentHash(), PLAN_HASH, SELECTED_HASH,
                CONFIG_HASH, fixture.targetHash());
    }

    private void insertAssessment(
            UUID journey, UUID workspace, Instant createdAt, String suffix, String assessmentHash
    ) throws Exception {
        Map<String, Object> document = new LinkedHashMap<>();
        document.put("journeyId", journey.toString());
        document.put("workspaceId", workspace.toString());
        document.put("idempotencyKey", "assessment-" + suffix);
        document.put("assessmentHash", assessmentHash);
        document.put("createdAt", createdAt.toString());
        document.put("diff", Map.of(
                "repositoryId", "repo", "base", Map.of("ref", "main", "commitHash", BASE_COMMIT),
                "head", Map.of("ref", "feature", "commitHash", HEAD_COMMIT),
                "snapshotHash", DIFF_SNAPSHOT_HASH, "diffHash", DIFF_HASH,
                "observedAt", createdAt.toString()));
        document.put("impact", Map.of("diffSnapshotHash", DIFF_SNAPSHOT_HASH, "impactHash", IMPACT_HASH));
        document.put("affectedTests", Map.of("diffSnapshotHash", DIFF_SNAPSHOT_HASH,
                "impactHash", IMPACT_HASH, "testSetHash", AFFECTED_HASH));
        document.put("plan", Map.of(
                "diffSnapshotHash", DIFF_SNAPSHOT_HASH, "impactHash", IMPACT_HASH,
                "affectedTestSetHash", AFFECTED_HASH, "status", "READY", "planHash", PLAN_HASH,
                "selectedTestSetHash", SELECTED_HASH,
                "selectedTests", List.of(Map.of("testId", "com.example.OrderTest", "rank", 1))));
        document.put("evaluation", Map.of(
                "status", "NOT_EVALUATED", "targetRecallBasisPoints", 9000,
                "targetPrecisionBasisPoints", 8000,
                "recall", Map.of("evaluated", false, "basisPoints", 0),
                "precision", Map.of("evaluated", false, "basisPoints", 0)));
        String json = MAPPER.writeValueAsString(document);
        try (Connection connection = connection(); PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_workspace_regression_assessments(
                    journey_id,workspace_id,idempotency_key,repository_id,base_ref,base_commit,
                    head_ref,head_commit,diff_snapshot_hash,diff_hash,impact_hash,affected_test_set_hash,
                    plan_status,plan_hash,selected_test_set_hash,evaluation_status,
                    recall_basis_points,precision_basis_points,target_recall_basis_points,
                    target_precision_basis_points,assessment_hash,document_hash,assessment_json,
                    observed_at,created_at
                ) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                """)) {
            int index = 1;
            statement.setObject(index++, journey); statement.setObject(index++, workspace);
            statement.setString(index++, "assessment-" + suffix); statement.setString(index++, "repo");
            statement.setString(index++, "main"); statement.setString(index++, BASE_COMMIT);
            statement.setString(index++, "feature"); statement.setString(index++, HEAD_COMMIT);
            statement.setString(index++, DIFF_SNAPSHOT_HASH); statement.setString(index++, DIFF_HASH);
            statement.setString(index++, IMPACT_HASH); statement.setString(index++, AFFECTED_HASH);
            statement.setString(index++, "READY"); statement.setString(index++, PLAN_HASH);
            statement.setString(index++, SELECTED_HASH); statement.setString(index++, "NOT_EVALUATED");
            statement.setObject(index++, null); statement.setObject(index++, null);
            statement.setInt(index++, 9000); statement.setInt(index++, 8000);
            statement.setString(index++, assessmentHash); statement.setString(index++, sha256(json));
            statement.setString(index++, json); statement.setTimestamp(index++, java.sql.Timestamp.from(createdAt));
            statement.setTimestamp(index, java.sql.Timestamp.from(createdAt)); statement.executeUpdate();
        }
    }

    private Registration register(Fixture fixture, String targetHash) throws SQLException {
        try (Connection connection = connection(); PreparedStatement statement = connection.prepareStatement("""
                SELECT pause_id,approval_id,target_hash,expires_at,created_new
                FROM register_workspace_regression_ci_approval(?,?,?,?,?,?,?,?,?,?)
                """)) {
            statement.setObject(1, fixture.workspaceId()); statement.setObject(2, fixture.runId());
            statement.setObject(3, fixture.ciStepId()); statement.setObject(4, fixture.ciRequestId());
            statement.setObject(5, fixture.runId()); statement.setString(6, SCOPE_HASH);
            statement.setString(7, fixture.assessmentHash()); statement.setString(8, CONFIG_HASH);
            statement.setString(9, targetHash); statement.setString(10, fixture.ciKey());
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return new Registration(result.getObject(1, UUID.class), result.getObject(2, UUID.class),
                        result.getString(3), result.getTimestamp(4).toInstant(), result.getBoolean(5));
            }
        }
    }

    private Decision decide(UUID approvalId, UUID decisionId, String decision, String actor, String key)
            throws SQLException {
        try (Connection connection = connection(); PreparedStatement statement = connection.prepareStatement("""
                SELECT decision_id,decision,approval_hash,target_hash,expires_at,created_new
                FROM decide_workspace_regression_ci_approval(?,?,?,?,?,?)
                """)) {
            statement.setObject(1, decisionId); statement.setObject(2, approvalId);
            statement.setString(3, decision); statement.setString(4, actor);
            statement.setString(5, sha256("reason:" + decision)); statement.setString(6, key);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                Instant decidedAt = instant("SELECT decided_at FROM agent_workspace_regression_ci_approval_decisions "
                        + "WHERE decision_id='" + decisionId + "'");
                return new Decision(result.getObject(1, UUID.class), approvalId, result.getString(2),
                        result.getString(3), result.getString(4), decidedAt,
                        result.getTimestamp(5).toInstant(), result.getBoolean(6));
            }
        }
    }

    private WaitResult waitForApproval(Fixture fixture, UUID pauseId) throws SQLException {
        try (Connection connection = connection(); PreparedStatement statement = connection.prepareStatement("""
                SELECT task_status,approval_id,approval_state,expires_at,target_hash
                FROM wait_workspace_regression_ci_approval(?,?,?,?)
                """)) {
            statement.setObject(1, pauseId); statement.setObject(2, fixture.ciTaskId());
            statement.setString(3, WORKER); statement.setLong(4, 1);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return new WaitResult(result.getString(1), result.getObject(2, UUID.class),
                        result.getString(3), result.getTimestamp(4).toInstant(), result.getString(5));
            }
        }
    }

    private Resume resume(UUID pauseId, UUID approvalId) throws SQLException {
        try (Connection connection = connection(); PreparedStatement statement = connection.prepareStatement("""
                SELECT task_status,resumed_new,approval_hash,approval_target_hash
                FROM resume_workspace_regression_ci_after_approval(?,?)
                """)) {
            statement.setObject(1, pauseId); statement.setObject(2, approvalId);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return new Resume(result.getString(1), result.getBoolean(2),
                        result.getString(3), result.getString(4));
            }
        }
    }

    private Renewal renew(UUID pauseId, String key) throws SQLException {
        try (Connection connection = connection(); PreparedStatement statement = connection.prepareStatement("""
                SELECT approval_id,expires_at,request_hash,created_new
                FROM renew_workspace_regression_ci_approval(?,?,?)
                """)) {
            statement.setObject(1, pauseId); statement.setString(2, CREATOR); statement.setString(3, key);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return new Renewal(result.getObject(1, UUID.class), result.getTimestamp(2).toInstant(),
                        result.getString(3), result.getBoolean(4));
            }
        }
    }

    private void appendReceipt(Fixture fixture, Decision decision, boolean replay) throws Exception {
        UUID receiptId = UUID.nameUUIDFromBytes((fixture.runId() + ":receipt").getBytes(StandardCharsets.UTF_8));
        Instant accepted = decision.decidedAt().plusMillis(100);
        Instant started = accepted.plusMillis(100);
        Instant finished = started.plusSeconds(1);
        Instant verified = finished.plusMillis(100);
        String bindingHash = "b".repeat(64);
        String digest = "d".repeat(64);
        String receiptHash = "e".repeat(64);
        Map<String, Object> binding = new LinkedHashMap<>();
        binding.put("workspaceId", fixture.workspaceId().toString());
        binding.put("bindingHash", bindingHash); binding.put("diffSnapshotHash", DIFF_SNAPSHOT_HASH);
        binding.put("baseCommit", BASE_COMMIT); binding.put("headCommit", HEAD_COMMIT);
        binding.put("assessmentHash", fixture.assessmentHash()); binding.put("regressionPlanHash", PLAN_HASH);
        binding.put("selectedTestSetHash", SELECTED_HASH); binding.put("approvalTargetHash", decision.targetHash());
        binding.put("approvalHash", decision.approvalHash()); binding.put("ciConfigurationHash", CONFIG_HASH);
        Map<String, Object> document = new LinkedHashMap<>();
        document.put("receiptId", receiptId.toString()); document.put("journeyId", fixture.runId().toString());
        document.put("receiptHash", receiptHash); document.put("verifierId", "ci-verifier");
        document.put("outcome", "SUCCEEDED"); document.put("exitCode", 0);
        document.put("resultDigest", digest); document.put("startedAt", started.toString());
        document.put("finishedAt", finished.toString()); document.put("verifiedAt", verified.toString());
        document.put("handle", Map.of("provider", "local", "project", "qa", "pipeline", "gradle",
                "externalRunId", "run-" + fixture.runId(), "attempt", 1,
                "requestBindingHash", bindingHash, "acceptedAt", accepted.toString()));
        document.put("binding", binding); document.put("executedTestIds", List.of("com.example.OrderTest"));
        document.put("evidence", List.of(Map.of("kind", "CI_RUN", "integrity", "VERIFIED",
                "contentHash", digest)));
        String json = MAPPER.writeValueAsString(document);
        try (Connection connection = connection(); PreparedStatement statement = connection.prepareStatement("""
                SELECT stored_hash,created_new FROM append_workspace_regression_ci_receipt(
                    ?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                """)) {
            int index = 1;
            statement.setObject(index++, receiptId); statement.setObject(index++, fixture.runId());
            statement.setObject(index++, fixture.workspaceId()); statement.setString(index++, fixture.ciKey());
            statement.setString(index++, "local"); statement.setString(index++, "qa");
            statement.setString(index++, "gradle"); statement.setString(index++, "run-" + fixture.runId());
            statement.setInt(index++, 1); statement.setString(index++, bindingHash);
            statement.setString(index++, DIFF_SNAPSHOT_HASH); statement.setString(index++, BASE_COMMIT);
            statement.setString(index++, HEAD_COMMIT); statement.setString(index++, PLAN_HASH);
            statement.setString(index++, SELECTED_HASH); statement.setString(index++, CONFIG_HASH);
            statement.setString(index++, fixture.assessmentHash());
            statement.setString(index++, decision.targetHash());
            statement.setString(index++, decision.approvalHash()); statement.setString(index++, "SUCCEEDED");
            statement.setInt(index++, 0); statement.setString(index++, digest);
            statement.setString(index++, "ci-verifier"); statement.setTimestamp(index++, java.sql.Timestamp.from(started));
            statement.setTimestamp(index++, java.sql.Timestamp.from(finished));
            statement.setTimestamp(index++, java.sql.Timestamp.from(verified));
            statement.setString(index++, receiptHash); statement.setString(index++, sha256(json));
            statement.setString(index, json);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                assertThat(result.getString(1)).isEqualTo(receiptHash);
                assertThat(result.getBoolean(2)).isEqualTo(!replay);
            }
        }
    }

    private void expireRequest(UUID approvalId) throws SQLException {
        execute("ALTER TABLE agent_workspace_regression_ci_approval_requests DISABLE TRIGGER "
                + "trg_j2_ci_approval_append_only");
        try {
            execute("""
                    WITH shifted AS (
                        SELECT now()-interval '30 minutes' AS requested_at,
                               now()-interval '10 minutes' AS expires_at
                    )
                    UPDATE agent_workspace_regression_ci_approval_requests request
                    SET requested_at=shifted.requested_at, expires_at=shifted.expires_at,
                        request_hash=workspace_regression_ci_approval_request_hash(
                            request.approval_id,request.pause_id,request.target_hash,
                            request.requested_by,request.idempotency_key,
                            shifted.requested_at,shifted.expires_at)
                    FROM shifted WHERE request.approval_id='%s'
                    """.formatted(approvalId));
        } finally {
            execute("ALTER TABLE agent_workspace_regression_ci_approval_requests ENABLE TRIGGER "
                    + "trg_j2_ci_approval_append_only");
        }
    }

    private String firstColumn(String table) {
        return switch (table) {
            case "agent_workspace_regression_ci_approval_decisions" -> "decision_id";
            case "agent_workspace_regression_ci_pause_approval_links" -> "pause_id";
            case "agent_workspace_regression_ci_resume_events" -> "resume_id";
            case "agent_workspace_regression_ci_approval_requests" -> "approval_id";
            default -> "pause_id";
        };
    }

    private void migrate() throws Exception {
        try (Connection connection = connection()) {
            execute(connection, "CREATE EXTENSION IF NOT EXISTS pgcrypto");
            for (String migration : List.of(
                    "V300__Create_agent_runtime_task_board.sql", "V315__Create_agent_task_workspaces.sql",
                    "V316__Add_agent_task_workspace_routes.sql", "V341__Fence_agent_runtime_task_leases.sql",
                    "V358__Version_workspace_route_definitions.sql", "V359__Create_durable_workspace_execution.sql",
                    "V364__Create_impact_regression_journey.sql",
                    "V384__Harden_impact_regression_json_bindings.sql")) {
                apply(connection, migration);
            }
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
            apply(connection, "V385__Add_exact_j2_ci_approval_gate.sql");
        }
    }

    private <T> List<T> concurrently(int count, SqlSupplier<T> supplier) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(count);
        CountDownLatch ready = new CountDownLatch(count);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                futures.add(executor.submit(() -> { ready.countDown(); start.await(); return supplier.get(); }));
            }
            ready.await(); start.countDown();
            List<T> values = new ArrayList<>();
            for (Future<T> future : futures) values.add(future.get());
            return List.copyOf(values);
        } finally {
            executor.shutdownNow();
        }
    }

    private Connection connection() throws SQLException {
        return DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    private void apply(Connection connection, String migration) throws SQLException, IOException {
        try (InputStream input = getClass().getResourceAsStream("/db/migration/" + migration)) {
            if (input == null) throw new IOException("Missing migration " + migration);
            execute(connection, new String(input.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    private void execute(String sql) throws SQLException { try (Connection connection = connection()) { execute(connection, sql); } }
    private void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) { statement.execute(sql); }
    }
    private Object scalar(String sql) throws SQLException {
        try (Connection connection = connection(); Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) { assertThat(result.next()).isTrue(); return result.getObject(1); }
    }
    private long count(String table) throws SQLException { return number("SELECT count(*) FROM " + table); }
    private long number(String sql) throws SQLException { return ((Number) scalar(sql)).longValue(); }
    private String text(String sql) throws SQLException { return String.valueOf(scalar(sql)); }
    private Instant instant(String sql) throws SQLException { return ((java.sql.Timestamp) scalar(sql)).toInstant(); }
    private String sha256(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (Exception error) { throw new IllegalStateException(error); }
    }
    private void assertSqlState(SqlAction action, String state) {
        assertThatThrownBy(action::run).isInstanceOf(SQLException.class)
                .satisfies(error -> assertThat(((SQLException) error).getSQLState()).isEqualTo(state));
    }

    private record Fixture(UUID boardId, UUID workspaceId, UUID runId, UUID planStepId, UUID ciStepId,
                           UUID planTaskId, UUID ciTaskId, UUID ciRequestId, String ciKey,
                           Instant createdAt, String assessmentHash, String targetHash) {}
    private record Registration(UUID pauseId, UUID approvalId, String targetHash,
                                Instant expiresAt, boolean createdNew) {}
    private record Decision(UUID decisionId, UUID approvalId, String decision, String approvalHash,
                            String targetHash, Instant decidedAt, Instant expiresAt, boolean createdNew) {}
    private record WaitResult(String taskStatus, UUID approvalId, String approvalState,
                              Instant expiresAt, String targetHash) {}
    private record Resume(String taskStatus, boolean createdNew, String approvalHash, String targetHash) {}
    private record Renewal(UUID approvalId, Instant expiresAt, String requestHash, boolean createdNew) {}
    @FunctionalInterface private interface SqlSupplier<T> { T get() throws Exception; }
    @FunctionalInterface private interface SqlAction { void run() throws Exception; }
}
