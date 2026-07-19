package com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory;

import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers(disabledWithoutDocker = true)
class J4FindingReviewPostgresTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("j4_finding_review")
            .withUsername("qa")
            .withPassword("qa");

    private static final String CREATOR = "j4-run-creator";
    private static final String REVIEWER = "j4-independent-reviewer";
    private static final String WORKER = "j4-review-worker";

    @Test
    void everyExactFindingRequiresOneIndependentImmutableDecisionBeforeResume() throws Exception {
        migrate();
        Fixture fixture = seed();
        Registration first = register(fixture);
        Registration replay = register(fixture);
        assertThat(first.createdNew()).isTrue();
        assertThat(replay.createdNew()).isFalse();
        assertThat(replay.pauseId()).isEqualTo(first.pauseId());

        assertSqlState(() -> execute("UPDATE agent_runtime_tasks SET status='WAITING_APPROVAL' WHERE id='"
                + fixture.reviewTaskId() + "'"), "42501");
        WaitResult waiting = waitForReview(fixture, first.pauseId());
        assertThat(waiting.taskStatus()).isEqualTo("WAITING_APPROVAL");
        assertThat(waiting.complete()).isFalse();

        assertSqlState(() -> decide(fixture, first.pauseId(), fixture.firstFindingId(),
                UUID.randomUUID(), "CONFIRMED", true, CREATOR, "self-review"), "42501");
        assertSqlState(() -> decide(fixture, first.pauseId(), fixture.firstFindingId(),
                UUID.randomUUID(), "CONFIRMED", false, REVIEWER, "not-reproduced"), "22023");

        UUID firstDecisionId = UUID.randomUUID();
        Decision firstDecision = decide(fixture, first.pauseId(), fixture.firstFindingId(),
                firstDecisionId, "CONFIRMED", true, REVIEWER, "first-decision");
        assertThat(firstDecision.createdNew()).isTrue();
        assertThat(firstDecision.complete()).isFalse();
        assertThat(firstDecision.taskStatus()).isEqualTo("WAITING_APPROVAL");
        assertSqlState(() -> decide(fixture, first.pauseId(), fixture.firstFindingId(),
                UUID.randomUUID(), "REJECTED", false, REVIEWER, "replacement"), "23505");
        assertSqlState(() -> decide(fixture, first.pauseId(), fixture.secondFindingId(),
                UUID.randomUUID(), "REJECTED", false, "another-reviewer", "other-reviewer"), "42501");

        UUID secondDecisionId = UUID.randomUUID();
        Decision completed = decide(fixture, first.pauseId(), fixture.secondFindingId(),
                secondDecisionId, "REJECTED", false, REVIEWER, "second-decision");
        assertThat(completed.complete()).isTrue();
        assertThat(completed.taskStatus()).isEqualTo("QUEUED");
        assertThat(completed.receiptHash()).matches("[0-9a-f]{64}");
        Decision exactReplay = decide(fixture, first.pauseId(), fixture.secondFindingId(),
                secondDecisionId, "REJECTED", false, REVIEWER, "second-decision");
        assertThat(exactReplay.createdNew()).isFalse();
        assertThat(exactReplay.receiptHash()).isEqualTo(completed.receiptHash());

        assertThat(number("SELECT count(*) FROM agent_exploratory_finding_review_decisions"))
                .isEqualTo(2);
        assertThat(number("SELECT count(*) FROM agent_task_workspace_step_events "
                + "WHERE event_type='J4_FINDING_REVIEW_COMPLETED_REQUEUED'")).isEqualTo(1);
        assertSqlState(() -> execute("DELETE FROM agent_exploratory_finding_review_decisions"), "42501");
        assertSqlState(() -> execute("UPDATE agent_exploratory_review_pauses SET requested_by=requested_by"),
                "42501");
    }

    private Fixture seed() throws Exception {
        UUID boardId = UUID.randomUUID();
        UUID rootTaskId = UUID.randomUUID();
        UUID reviewTaskId = UUID.randomUUID();
        UUID workspaceId = UUID.randomUUID();
        UUID workspaceRunId = UUID.randomUUID();
        UUID assistantRunId = UUID.randomUUID();
        UUID reviewStepId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        Scope scope = new Scope(workspaceId, boardId, rootTaskId);

        try (Connection connection = connection()) {
            execute(connection, "INSERT INTO agent_runtime_task_boards(id,name) VALUES ('"
                    + boardId + "','J4 review')");
            execute(connection, """
                    INSERT INTO agent_runtime_tasks(
                        id,board_id,status,assigned_agent,capability_profile,input_payload,
                        failure_count,claim_version,created_at,updated_at
                    ) VALUES
                    ('%s','%s','RUNNING','root','AGENT','{}',0,1,now(),now()),
                    ('%s','%s','RUNNING','reviewer','AGENT','{}',0,1,now(),now())
                    """.formatted(rootTaskId, boardId, reviewTaskId, boardId));
            execute(connection, """
                    INSERT INTO agent_task_workspaces(
                        id,task_board_id,task_id,task_title,status,repo_root,worktree_path,
                        base_ref,branch_name,runtime_mode_id,runtime_mode_fingerprint,
                        runtime_profile_status,runtime_profile_json,created_by,cleanup_required,warnings_json
                    ) VALUES ('%s','%s','%s','J4','READY','/repo','/work','main','codex/j4',
                        'AGENT_DEFAULT','fp','FROZEN','{}','%s',false,'[]')
                    """.formatted(workspaceId, boardId, rootTaskId, CREATOR));
            execute(connection, """
                    INSERT INTO agent_task_workspace_runs(
                        id,workspace_id,board_id,route_id,route_journey,route_schema_version,
                        route_definition_id,route_definition_version,route_definition_hash,
                        route_snapshot_hash,route_snapshot_json,runtime_mode_id,runtime_mode_fingerprint,
                        runtime_profile_hash,runtime_profile_json,idempotency_key,plan_hash,plan_json,
                        tenant_id,project_id,session_id,created_by
                    ) VALUES ('%s','%s','%s',gen_random_uuid(),'J4_EXPLORATORY_UI',1,
                        'workspace.j4.exploratory-ui',1,repeat('1',64),repeat('2',64),'{}',
                        'AGENT_DEFAULT','fp',repeat('3',64),'{}','j4-run',repeat('4',64),'{}',
                        'tenant-j4','%s','%s','%s')
                    """.formatted(workspaceRunId, workspaceId, boardId, projectId, sessionId, CREATOR));
            execute(connection, """
                    INSERT INTO agent_task_workspace_run_steps(
                        id,run_id,step_key,queue_task_id,capability_id,capability_version,
                        capability_type,assigned_agent,capability_profile,input_payload_json,input_hash
                    ) VALUES ('%s','%s','finding-review','%s','qa.ui.finding-review','1',
                        'SYSTEM_AGENT','reviewer','AGENT','{}',repeat('5',64))
                    """.formatted(reviewStepId, workspaceRunId, reviewTaskId));
            execute(connection, """
                    INSERT INTO agent_qa_assistant_run_bindings(
                        assistant_run_id,workspace_run_id,workspace_id,tenant_id,project_id,session_id,
                        idempotency_key,scope_hash,intent,plan_hash,approval_hash,step_set_hash,
                        binding_hash,ordered_step_codes_json,acceptance_hash,requested_at,accepted_at
                    ) VALUES ('%s','%s','%s','tenant-j4','%s','%s','assistant-j4',repeat('6',64),
                        'J4_EXPLORATORY_UI',repeat('7',64),repeat('8',64),repeat('9',64),repeat('a',64),
                        '["finding-review"]',repeat('b',64),now()-interval '1 minute',now()-interval '1 minute')
                    """.formatted(assistantRunId, workspaceRunId, workspaceId, projectId, sessionId));
            execute(connection, """
                    INSERT INTO agent_runtime_task_leases(
                        task_id,worker_id,claimed_at,heartbeat_at,expires_at,fencing_token
                    ) VALUES ('%s','%s',now(),now(),now()+interval '10 minutes',1)
                    """.formatted(reviewTaskId, WORKER));
        }

        ExploratoryTestFixtures.InMemoryRepository memory = new ExploratoryTestFixtures.InMemoryRepository();
        ExploratoryJourneyService service = new ExploratoryJourneyService(
                new ExploratoryTestFixtures.FakeBrowser(),
                new ExploratoryTestFixtures.FakeBrowserVerifier(), memory,
                ExploratoryTestFixtures.HASHING);
        ExplorationPlan plan = service.prepare(ExploratoryTestFixtures.prepareCommand(
                scope, ExploratorySafetyPolicy.POLICY_VERSION)).block();
        ExplorationRun run = service.run(new RunCommand(UUID.randomUUID(), plan,
                List.of(ExploratoryTestFixtures.action(1)), ExploratoryTestFixtures.NOW)).block();
        Finding first = ExploratoryTestFixtures.finding(run);
        Finding second = new Finding(UUID.randomUUID(), FindingSeverity.LOW,
                ExploratoryTestFixtures.safe("Вторая точная находка"),
                ExploratoryTestFixtures.safe("Наблюдение требует проверки"),
                ExploratoryTestFixtures.safe("Проверяющий выносит решение"),
                first.reproductionActionIds(), first.evidenceArtifactIds());
        FindingPackage findings = service.recordFindings(new FindingCommand(
                UUID.randomUUID(), run, List.of(first, second),
                ExploratoryTestFixtures.NOW.plusSeconds(50))).block();
        try (Connection connection = connection()) {
            appendPlan(connection, plan);
            appendRun(connection, run);
            appendFindings(connection, findings);
        }
        return new Fixture(workspaceRunId, reviewStepId, reviewTaskId, findings.packageId(),
                findings.packageHash(), first.findingId(), second.findingId());
    }

    private Registration register(Fixture fixture) throws SQLException {
        UUID pauseId = stable("pause:" + fixture.packageId());
        UUID reviewId = stable("review:" + fixture.packageId());
        String key = "j4-finding-review:" + fixture.workspaceRunId() + ":" + fixture.reviewStepId()
                + ":" + fixture.packageId() + ":" + fixture.packageHash().substring(0, 16);
        try (Connection connection = connection(); PreparedStatement statement = connection.prepareStatement("""
                SELECT pause_id, review_id, review_task_id, package_hash, created_new
                FROM register_agent_exploratory_review_pause(?,?,?,?,?,?)
                """)) {
            statement.setObject(1, pauseId);
            statement.setObject(2, reviewId);
            statement.setObject(3, fixture.packageId());
            statement.setObject(4, fixture.workspaceRunId());
            statement.setObject(5, fixture.reviewStepId());
            statement.setString(6, key);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return new Registration(result.getObject(1, UUID.class), result.getObject(2, UUID.class),
                        result.getObject(3, UUID.class), result.getString(4).trim(), result.getBoolean(5));
            }
        }
    }

    private WaitResult waitForReview(Fixture fixture, UUID pauseId) throws SQLException {
        try (Connection connection = connection(); PreparedStatement statement = connection.prepareStatement(
                "SELECT * FROM wait_agent_exploratory_finding_review(?,?,?,?)")) {
            statement.setObject(1, pauseId);
            statement.setObject(2, fixture.reviewTaskId());
            statement.setString(3, WORKER);
            statement.setLong(4, 1);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return new WaitResult(result.getString("task_status"),
                        result.getBoolean("review_complete"), result.getString("receipt_hash").trim());
            }
        }
    }

    private Decision decide(
            Fixture fixture, UUID pauseId, UUID findingId, UUID decisionId,
            String verdict, boolean reproduced, String reviewer, String key
    ) throws SQLException {
        try (Connection connection = connection(); PreparedStatement statement = connection.prepareStatement(
                "SELECT * FROM decide_agent_exploratory_finding_review(?,?,?,?,?,?,?,?)")) {
            statement.setObject(1, decisionId);
            statement.setObject(2, pauseId);
            statement.setObject(3, findingId);
            statement.setString(4, verdict);
            statement.setBoolean(5, reproduced);
            statement.setString(6, reviewer);
            statement.setString(7, ExploratoryTestFixtures.sha("note:" + key));
            statement.setString(8, key);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return new Decision(result.getObject("decision_id", UUID.class),
                        result.getString("decision_hash").trim(), result.getBoolean("review_complete"),
                        result.getString("task_status"), result.getString("receipt_hash").trim(),
                        result.getBoolean("created_new"));
            }
        }
    }

    private void appendPlan(Connection connection, ExplorationPlan plan) throws Exception {
        ExploratoryHashing.EncodedDocument document = ExploratoryTestFixtures.HASHING.encode(plan);
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT * FROM append_agent_exploratory_plan(?,?,?,?,?,?,?,?,?,?,?)")) {
            statement.setObject(1, plan.journeyId()); statement.setObject(2, plan.planId());
            statement.setObject(3, plan.scope().workspaceId()); statement.setObject(4, plan.scope().taskBoardId());
            statement.setObject(5, plan.scope().taskId()); statement.setString(6, plan.idempotencyKey());
            statement.setString(7, plan.policyVersion()); statement.setString(8, plan.planHash());
            statement.setString(9, document.documentHash()); statement.setString(10, document.json());
            statement.setObject(11, OffsetDateTime.ofInstant(plan.createdAt(), ZoneOffset.UTC));
            statement.executeQuery().close();
        }
    }

    private void appendRun(Connection connection, ExplorationRun run) throws Exception {
        ExploratoryHashing.EncodedDocument document = ExploratoryTestFixtures.HASHING.encode(run);
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT * FROM append_agent_exploratory_run(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
            statement.setObject(1, run.runId()); statement.setObject(2, run.journeyId());
            statement.setObject(3, run.scope().workspaceId()); statement.setObject(4, run.planId());
            statement.setString(5, run.idempotencyKey()); statement.setString(6, run.state().name());
            statement.setString(7, run.planHash()); statement.setString(8, run.actionPlanHash());
            statement.setString(9, run.traceHash()); statement.setInt(10, run.trace().size());
            statement.setString(11, run.runHash()); statement.setString(12, document.documentHash());
            statement.setString(13, document.json());
            statement.setObject(14, OffsetDateTime.ofInstant(run.startedAt(), ZoneOffset.UTC));
            statement.setObject(15, OffsetDateTime.ofInstant(run.finishedAt(), ZoneOffset.UTC));
            statement.executeQuery().close();
        }
    }

    private void appendFindings(Connection connection, FindingPackage findings) throws Exception {
        ExploratoryHashing.EncodedDocument document = ExploratoryTestFixtures.HASHING.encode(findings);
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT * FROM append_agent_exploratory_findings(?,?,?,?,?,?,?,?,?,?,?,?)")) {
            statement.setObject(1, findings.packageId()); statement.setObject(2, findings.journeyId());
            statement.setObject(3, findings.runId()); statement.setObject(4, findings.scope().workspaceId());
            statement.setString(5, findings.idempotencyKey()); statement.setString(6, findings.state().name());
            statement.setString(7, findings.runHash()); statement.setString(8, findings.traceHash());
            statement.setString(9, findings.packageHash()); statement.setString(10, document.documentHash());
            statement.setString(11, document.json());
            statement.setObject(12, OffsetDateTime.ofInstant(findings.createdAt(), ZoneOffset.UTC));
            statement.executeQuery().close();
        }
    }

    private void migrate() throws Exception {
        try (Connection connection = connection()) {
            execute(connection, "CREATE EXTENSION IF NOT EXISTS pgcrypto");
            for (String migration : List.of(
                    "V300__Create_agent_runtime_task_board.sql",
                    "V315__Create_agent_task_workspaces.sql",
                    "V316__Add_agent_task_workspace_routes.sql",
                    "V341__Fence_agent_runtime_task_leases.sql",
                    "V358__Version_workspace_route_definitions.sql",
                    "V359__Create_durable_workspace_execution.sql",
                    "V364__Create_impact_regression_journey.sql",
                    "V367__Create_exploratory_ui_journey.sql",
                    "V371__Create_qa_assistant_journal.sql",
                    "V375__Bind_qa_assistant_to_workspace_execution.sql",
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
            apply(connection, "V398__Create_j4_durable_finding_review.sql");
            applyJ4HashFramingRepair(connection);
        }
    }

    private void applyJ4HashFramingRepair(Connection connection) throws Exception {
        String repair = migrationSql("V404__Repair_runtime_hash_framing.sql");
        String frame = repair.substring(
                repair.indexOf("CREATE OR REPLACE FUNCTION agent_runtime_hash_frame_v1"),
                repair.indexOf("CREATE OR REPLACE FUNCTION agent_release_selection_hash"));
        String j4 = repair.substring(
                repair.indexOf("CREATE OR REPLACE FUNCTION agent_exploratory_review_pause_hash"),
                repair.indexOf("CREATE OR REPLACE FUNCTION workspace_j5_dangerous_approval_decision_hash"));
        execute(connection, frame + System.lineSeparator() + j4);
    }

    private void apply(Connection connection, String migration) throws Exception {
        execute(connection, migrationSql(migration));
    }

    private String migrationSql(String migration) throws Exception {
        try (InputStream stream = getClass().getClassLoader().getResourceAsStream("db/migration/" + migration)) {
            if (stream == null) throw new IllegalStateException("Missing migration " + migration);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private Connection connection() throws SQLException {
        return DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    private void execute(String sql) throws SQLException {
        try (Connection connection = connection()) { execute(connection, sql); }
    }

    private void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) { statement.execute(sql); }
    }

    private long number(String sql) throws SQLException {
        try (Connection connection = connection(); Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private void assertSqlState(SqlCall call, String state) {
        assertThatThrownBy(call::run).isInstanceOf(SQLException.class)
                .extracting(error -> ((SQLException) error).getSQLState()).isEqualTo(state);
    }

    private UUID stable(String seed) {
        return UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8));
    }

    @FunctionalInterface
    private interface SqlCall { void run() throws Exception; }

    private record Fixture(
            UUID workspaceRunId, UUID reviewStepId, UUID reviewTaskId,
            UUID packageId, String packageHash, UUID firstFindingId, UUID secondFindingId
    ) { }
    private record Registration(
            UUID pauseId, UUID reviewId, UUID reviewTaskId, String packageHash, boolean createdNew
    ) { }
    private record WaitResult(String taskStatus, boolean complete, String receiptHash) { }
    private record Decision(
            UUID decisionId, String decisionHash, boolean complete,
            String taskStatus, String receiptHash, boolean createdNew
    ) { }
}
