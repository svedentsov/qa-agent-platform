package com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.spi.ConnectionFactories;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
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
import java.time.Duration;
import java.time.Instant;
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

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class RequirementJ1OperationalPostgresTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("j1_operational")
            .withUsername("qa")
            .withPassword("qa");

    private static final UUID BOARD_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID WORKSPACE_ID = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID RUN_ID = UUID.fromString("00000000-0000-0000-0000-000000000003");
    private static final UUID REVIEW_STEP_ID = UUID.fromString("00000000-0000-0000-0000-000000000004");
    private static final UUID PUBLISH_STEP_ID = UUID.fromString("00000000-0000-0000-0000-000000000005");
    private static final UUID REVIEW_TASK_ID = UUID.fromString("00000000-0000-0000-0000-000000000006");
    private static final UUID PUBLISH_TASK_ID = UUID.fromString("00000000-0000-0000-0000-000000000007");
    private static final UUID JOURNEY_ID = UUID.fromString("00000000-0000-0000-0000-000000000008");
    private static final UUID CHANGE_SET_ID = UUID.fromString("00000000-0000-0000-0000-000000000009");
    private static final UUID PROJECT_ID = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID SESSION_ID = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    private static final UUID ASSISTANT_RUN_ID = UUID.fromString("00000000-0000-0000-0000-00000000000c");
    private static final UUID CANDIDATE_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final String CHANGE_HASH = "3".repeat(64);
    private static final String TENANT = "tenant-a";

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    @Test
    void pauseResumeAndRealTmsPublicationAreConcurrentIdempotentAndReplaySafe() throws Exception {
        migrate();
        seedExecutionAndPreparedChangeSet();

        List<PauseRow> registrations = concurrently(10, this::registerPause);
        assertThat(registrations).extracting(PauseRow::pauseId).containsOnly(registrations.getFirst().pauseId());
        assertThat(registrations).extracting(PauseRow::approvalId).containsOnly(registrations.getFirst().approvalId());
        assertThat(count("agent_requirement_publish_pauses")).isEqualTo(1);
        assertThat(count("agent_requirement_change_set_approval_requests")).isEqualTo(1);
        PauseRow pause = registrations.getFirst();

        seedAssistantRunBinding();
        RequirementPublishPauseCoordinator coordinator = new RequirementPublishPauseCoordinator(
                databaseClient(),
                org.mockito.Mockito.mock(RequirementChangeSetApprovalWorkflow.class),
                org.mockito.Mockito.mock(com.svedentsov.qa.shared.security.SecurityContextAccessor.class)
        );
        RequirementPublishPauseCoordinator.PauseView discovered = coordinator.findByAssistantRun(
                ASSISTANT_RUN_ID, WORKSPACE_ID, new Scope(TENANT, PROJECT_ID, SESSION_ID)
        ).block(Duration.ofSeconds(20));
        assertThat(discovered).isNotNull();
        assertThat(discovered.pauseId()).isEqualTo(pause.pauseId());
        assertThat(discovered.approvalId()).isEqualTo(pause.approvalId());
        assertThat(coordinator.findByAssistantRun(
                UUID.randomUUID(), WORKSPACE_ID, new Scope(TENANT, PROJECT_ID, SESSION_ID)
        ).blockOptional()).isEmpty();

        execute("UPDATE agent_runtime_tasks SET status='SUCCEEDED' WHERE id='" + REVIEW_TASK_ID + "'");
        assertThat(registerPause()).isEqualTo(pause);

        execute("UPDATE agent_runtime_tasks SET status='RUNNING', claim_version=1 WHERE id='"
                + PUBLISH_TASK_ID + "'");
        execute("""
                INSERT INTO agent_runtime_task_leases(
                    task_id, worker_id, claimed_at, heartbeat_at, expires_at, fencing_token
                ) VALUES ('%s', 'worker-a', now(), now(), now() + interval '5 minutes', 1)
                """.formatted(PUBLISH_TASK_ID));
        WaitRow waiting = waitForApproval(pause.pauseId());
        assertThat(waiting.taskStatus()).isEqualTo("WAITING_APPROVAL");
        assertThat(waiting.approvalState()).isEqualTo("PENDING");
        assertThat(waitForApproval(pause.pauseId())).isEqualTo(waiting);
        assertThat(number("SELECT count(*) FROM agent_task_workspace_step_events "
                + "WHERE step_id='" + PUBLISH_STEP_ID
                + "' AND event_type='J1_APPROVAL_WAIT_STARTED'"))
                .isEqualTo(1);
        assertThat(text("SELECT status FROM agent_runtime_tasks WHERE id='" + PUBLISH_TASK_ID + "'"))
                .isEqualTo("WAITING_APPROVAL");
        assertThat(number("SELECT failure_count FROM agent_runtime_tasks WHERE id='" + PUBLISH_TASK_ID + "'"))
                .isZero();
        assertThat(number("SELECT count(*) FROM agent_runtime_task_leases WHERE task_id='"
                + PUBLISH_TASK_ID + "'"))
                .isZero();
        assertThat(number("SELECT count(*) FROM agent_task_workspace_step_receipts WHERE step_id='"
                + PUBLISH_STEP_ID + "'"))
                .isZero();
        assertSqlState(() -> execute("UPDATE agent_runtime_tasks SET status='QUEUED' WHERE id='"
                + PUBLISH_TASK_ID + "'"), "42501");

        decide(pause.approvalId(), "REJECTED", "reviewer-a", "reject-key");
        assertSqlState(() -> resume(pause.pauseId(), pause.approvalId()), "42501");
        assertThat(text("SELECT status FROM agent_runtime_tasks WHERE id='" + PUBLISH_TASK_ID + "'"))
                .isEqualTo("WAITING_APPROVAL");

        List<UUID> renewed = concurrently(8,
                () -> renew(pause.pauseId(), "renew-requester", "renew-exact-key"));
        assertThat(renewed).containsOnly(renewed.getFirst());
        UUID currentApproval = renewed.getFirst();
        assertThat(registerPause()).isEqualTo(pause);
        decide(currentApproval, "APPROVED", "independent-reviewer", "approve-key");
        List<ResumeRow> resumes = concurrently(12, () -> resume(pause.pauseId(), currentApproval));
        assertThat(resumes.stream().filter(ResumeRow::resumedNew).count()).isEqualTo(1);
        assertThat(resumes).extracting(ResumeRow::taskStatus).containsOnly("QUEUED");
        assertThat(renew(pause.pauseId(), "renew-requester", "renew-exact-key"))
                .isEqualTo(currentApproval);
        assertThat(count("agent_requirement_publish_resume_events")).isEqualTo(1);
        assertThat(text("SELECT status FROM agent_runtime_tasks WHERE id='" + PUBLISH_TASK_ID + "'"))
                .isEqualTo("QUEUED");
        execute("UPDATE agent_runtime_tasks SET status='SUCCEEDED' WHERE id='"
                + PUBLISH_TASK_ID + "'");
        ResumeRow terminalReplay = resume(pause.pauseId(), currentApproval);
        assertThat(terminalReplay.taskStatus()).isEqualTo("SUCCEEDED");
        assertThat(terminalReplay.resumedNew()).isFalse();
        assertSqlState(() -> resume(pause.pauseId(), pause.approvalId()), "23505");

        PublicationRequest request = seedClaimedPublication(pause.publicationId());
        List<String> concurrentServerReceipts = concurrently(12,
                () -> localPublish(request.publicationId(), request.requestHash()));
        assertThat(concurrentServerReceipts).containsOnly(concurrentServerReceipts.getFirst());
        PostgresRequirementTmsPublisher publisher = new PostgresRequirementTmsPublisher(
                databaseClient(), mapper);
        List<TmsServerConfirmation> confirmations = List.of(
                publisher.publish(request).block(Duration.ofSeconds(20)),
                publisher.publish(request).block(Duration.ofSeconds(20)));
        assertThat(confirmations).doesNotContainNull();
        assertThat(confirmations).extracting(TmsServerConfirmation::receiptId)
                .containsOnly(confirmations.getFirst().receiptId());
        assertThat(confirmations).extracting(TmsServerConfirmation::serverReceiptId)
                .containsOnly(confirmations.getFirst().serverReceiptId());
        assertThat(count("agent_requirement_local_tms_receipts")).isEqualTo(1);
        assertThat(count("agent_requirement_local_tms_case_results")).isEqualTo(1);
        assertThat(count("test_cases")).isEqualTo(1);
        String remoteCaseId = confirmations.getFirst().publishedCases().getFirst().remoteCaseId();
        assertThat(UUID.fromString(remoteCaseId)).isNotEqualTo(CANDIDATE_ID);
        assertThat(text("SELECT id::text FROM test_cases")).isEqualTo(remoteCaseId);
        assertThat(text("SELECT status FROM test_cases")).isEqualTo("ACTIVE");
        assertThat(text("SELECT approved_by FROM test_cases")).isEqualTo("independent-reviewer");
        assertThat(number("SELECT j1_revision FROM test_cases")).isEqualTo(1);
        assertSqlState(() -> scalar("SELECT publish_requirement_change_set_to_local_tms('"
                + pause.publicationId() + "', repeat('9',64))"), "55000");
        assertSqlState(() -> execute("UPDATE agent_requirement_local_tms_receipts "
                + "SET server_id='substituted'"), "23514");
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
                    "V363__Create_requirement_to_tests_journey.sql",
                    "V375__Bind_qa_assistant_to_workspace_execution.sql",
                    "V379__Bind_j1_verified_context_and_change_set_approval.sql")) {
                apply(connection, migration);
            }
            execute(connection, """
                    CREATE TABLE test_case_projects (
                        id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                        name VARCHAR(255) NOT NULL,
                        status VARCHAR(50) NOT NULL DEFAULT 'ACTIVE',
                        created_by VARCHAR(255) NOT NULL,
                        created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
                        updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
                    );
                    CREATE TABLE test_cases (
                        id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                        project_id UUID NOT NULL REFERENCES test_case_projects(id),
                        source_id UUID, title VARCHAR(512) NOT NULL, description TEXT,
                        type VARCHAR(50) NOT NULL, priority VARCHAR(50) NOT NULL,
                        status VARCHAR(50) NOT NULL, preconditions TEXT,
                        steps JSONB NOT NULL, expected_result TEXT NOT NULL,
                        test_data JSONB, automated BOOLEAN NOT NULL DEFAULT false,
                        automated_test_id UUID, input_tokens BIGINT DEFAULT 0,
                        output_tokens BIGINT DEFAULT 0, generation_duration_ms BIGINT DEFAULT 0,
                        progress INTEGER DEFAULT 0, created_by VARCHAR(255) NOT NULL,
                        created_at TIMESTAMPTZ NOT NULL DEFAULT now(), updated_by VARCHAR(255),
                        updated_at TIMESTAMPTZ NOT NULL DEFAULT now(), approved_by VARCHAR(255),
                        approved_at TIMESTAMPTZ
                    )
                    """);
            apply(connection, "V380__Operationalize_j1_requirement_to_tests.sql");
        }
    }

    private void seedExecutionAndPreparedChangeSet() throws SQLException {
        execute("INSERT INTO test_case_projects(id,name,status,created_by) VALUES ('"
                + PROJECT_ID + "','J1','ACTIVE','seed')");
        execute("""
                INSERT INTO agent_runtime_task_boards(
                    id,tenant_id,project_id,workspace_id,session_id,name
                ) VALUES ('%s','%s','%s','%s','%s','J1')
                """.formatted(BOARD_ID, TENANT, PROJECT_ID, WORKSPACE_ID, SESSION_ID));
        execute("""
                INSERT INTO agent_task_workspaces(
                    id,task_board_id,task_title,status,repo_root,worktree_path,base_ref,
                    branch_name,runtime_mode_id,runtime_mode_fingerprint,
                    runtime_profile_status,runtime_profile_json,created_by,
                    cleanup_required,warnings_json
                ) VALUES ('%s','%s','J1','READY','/r','/w','main','local-operator/j1',
                    'AGENT_DEFAULT','fp','FROZEN','{}','seed',false,'[]')
                """.formatted(WORKSPACE_ID, BOARD_ID));
        execute("""
                INSERT INTO agent_runtime_tasks(
                    id,board_id,status,assigned_agent,capability_profile,input_payload,
                    failure_count,claim_version,created_at,updated_at
                ) VALUES
                ('%s','%s','RUNNING','review','AGENT','{}',0,1,now(),now()),
                ('%s','%s','QUEUED','publish','TMS','{}',0,0,now(),now())
                """.formatted(REVIEW_TASK_ID, BOARD_ID, PUBLISH_TASK_ID, BOARD_ID));
        execute("""
                INSERT INTO agent_task_workspace_runs(
                    id,workspace_id,board_id,route_id,route_journey,route_schema_version,
                    route_definition_id,route_definition_version,route_definition_hash,
                    route_snapshot_hash,route_snapshot_json,runtime_mode_id,
                    runtime_mode_fingerprint,runtime_profile_hash,runtime_profile_json,
                    idempotency_key,plan_hash,plan_json,tenant_id,project_id,session_id,created_by
                ) VALUES ('%s','%s','%s',gen_random_uuid(),'J1_REQUIREMENTS_TO_TESTS',1,
                    'workspace.j1.requirements-to-tests',1,repeat('a',64),repeat('b',64),'{}',
                    'AGENT_DEFAULT','fp',repeat('c',64),'{}','run-key',repeat('d',64),'{}',
                    '%s','%s','%s','seed')
                """.formatted(RUN_ID, WORKSPACE_ID, BOARD_ID, TENANT, PROJECT_ID, SESSION_ID));
        execute("""
                INSERT INTO agent_task_workspace_run_steps(
                    id,run_id,step_key,queue_task_id,capability_id,capability_version,
                    capability_type,assigned_agent,capability_profile,input_payload_json,input_hash
                ) VALUES
                ('%s','%s','review-and-dedup','%s','qa.tests.review','1','SYSTEM_AGENT',
                    'review','AGENT','{}',repeat('e',64)),
                ('%s','%s','approved-tms-publication','%s','qa.tms.publish','1','PIPELINE',
                    'publish','TMS','{}',repeat('f',64))
                """.formatted(
                REVIEW_STEP_ID, RUN_ID, REVIEW_TASK_ID,
                PUBLISH_STEP_ID, RUN_ID, PUBLISH_TASK_ID));
        execute("INSERT INTO agent_task_workspace_run_step_dependencies(run_id,step_id,depends_on_step_id) "
                + "VALUES ('" + RUN_ID + "','" + PUBLISH_STEP_ID + "','" + REVIEW_STEP_ID + "')");
        execute("""
                INSERT INTO agent_requirement_journeys(
                    id,workspace_id,request_key,tenant_id,project_id,session_id,
                    requirement_id,requirement_hash,requirement_json,preparation_hash,
                    preparation_json,initial_state,created_by
                ) VALUES ('%s','%s','req','%s','%s','%s',gen_random_uuid(),repeat('1',64),
                    '{}',repeat('2',64),'{}','READY_FOR_APPROVAL','seed')
                """.formatted(JOURNEY_ID, WORKSPACE_ID, TENANT, PROJECT_ID, SESSION_ID));
        execute("""
                INSERT INTO agent_requirement_change_sets(
                    id,journey_id,requirement_id,plan_id,change_set_hash,change_set_json
                ) VALUES ('%s','%s',gen_random_uuid(),gen_random_uuid(),repeat('3',64),'{}')
                """.formatted(CHANGE_SET_ID, JOURNEY_ID));
        execute("""
                INSERT INTO agent_requirement_journey_events(
                    event_id,journey_id,state,event_type,change_set_id
                ) VALUES (gen_random_uuid(),'%s','READY_FOR_APPROVAL','READY','%s')
                """.formatted(JOURNEY_ID, CHANGE_SET_ID));
    }

    private PauseRow registerPause() throws SQLException {
        try (Connection connection = connection(); PreparedStatement statement = connection.prepareStatement("""
                SELECT pause_id,publication_id,publish_task_id,approval_id
                FROM register_requirement_publish_pause(?,?,?,?,?,?,?,?,?)
                """)) {
            statement.setObject(1, WORKSPACE_ID);
            statement.setObject(2, RUN_ID);
            statement.setObject(3, REVIEW_STEP_ID);
            statement.setObject(4, JOURNEY_ID);
            statement.setObject(5, CHANGE_SET_ID);
            statement.setString(6, CHANGE_HASH);
            statement.setString(7, TENANT);
            statement.setObject(8, PROJECT_ID);
            statement.setObject(9, SESSION_ID);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return new PauseRow(
                        result.getObject(1, UUID.class), result.getObject(2, UUID.class),
                        result.getObject(3, UUID.class), result.getObject(4, UUID.class));
            }
        }
    }

    private void seedAssistantRunBinding() throws SQLException {
        execute("""
                INSERT INTO agent_qa_assistant_run_bindings(
                    assistant_run_id,workspace_run_id,workspace_id,tenant_id,project_id,session_id,
                    idempotency_key,scope_hash,intent,plan_hash,approval_hash,step_set_hash,binding_hash,
                    ordered_step_codes_json,verified_context_json,verified_context_hash,acceptance_hash,
                    requested_at,accepted_at
                ) VALUES (
                    '%s','%s','%s','%s','%s','%s','assistant-j1-ui',
                    repeat('a',64),'J1_REQUIREMENTS_TO_TESTS',repeat('b',64),repeat('c',64),
                    repeat('d',64),repeat('e',64),'["J1-1"]','[]',
                    'c82cab9babf8a4c980493f03f693f6f0c2dca25883eae5bd9ce73bec3e95e9fa',
                    repeat('f',64),now(),now()
                )
                """.formatted(ASSISTANT_RUN_ID, RUN_ID, WORKSPACE_ID, TENANT, PROJECT_ID, SESSION_ID));
    }

    private WaitRow waitForApproval(UUID pauseId) throws SQLException {
        try (Connection connection = connection(); PreparedStatement statement = connection.prepareStatement("""
                SELECT task_status,approval_id,approval_state
                FROM wait_requirement_publish_approval(?,?,?,?,?,?)
                """)) {
            statement.setObject(1, pauseId);
            statement.setObject(2, PUBLISH_TASK_ID);
            statement.setString(3, "worker-a");
            statement.setLong(4, 1);
            statement.setString(5, "J1_APPROVAL_PENDING");
            statement.setString(6, "NOT_EVALUATED");
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return new WaitRow(result.getString(1), result.getObject(2, UUID.class), result.getString(3));
            }
        }
    }

    private void decide(UUID approvalId, String decision, String actor, String key) throws SQLException {
        try (Connection connection = connection(); PreparedStatement statement = connection.prepareStatement("""
                SELECT decision_id FROM decide_requirement_change_set_approval(
                    ?,?,?,?,?,?
                )
                """)) {
            statement.setObject(1, UUID.nameUUIDFromBytes((approvalId + key).getBytes(StandardCharsets.UTF_8)));
            statement.setObject(2, approvalId);
            statement.setString(3, decision);
            statement.setString(4, actor);
            statement.setString(5, sha256("reason:" + decision));
            statement.setString(6, key);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
            }
        }
    }

    private UUID renew(UUID pauseId, String actor, String key) throws SQLException {
        try (Connection connection = connection(); PreparedStatement statement = connection.prepareStatement("""
                SELECT approval_id FROM renew_requirement_publish_pause(?,?,?)
                """)) {
            statement.setObject(1, pauseId);
            statement.setString(2, actor);
            statement.setString(3, key);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getObject(1, UUID.class);
            }
        }
    }

    private ResumeRow resume(UUID pauseId, UUID approvalId) throws SQLException {
        try (Connection connection = connection(); PreparedStatement statement = connection.prepareStatement("""
                SELECT task_status,resumed_new
                FROM resume_requirement_publish_after_approval(?,?)
                """)) {
            statement.setObject(1, pauseId);
            statement.setObject(2, approvalId);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return new ResumeRow(result.getString(1), result.getBoolean(2));
            }
        }
    }

    private PublicationRequest seedClaimedPublication(UUID publicationId) throws Exception {
        UUID domainApproval = UUID.randomUUID();
        execute("""
                INSERT INTO agent_requirement_publication_approvals(
                    approval_id,workspace_id,journey_id,change_set_id,change_set_hash,
                    tenant_id,project_id,session_id,authority_id,approved_by,
                    approval_token_hash,approved_at,expires_at,verifier_id,
                    verification_evidence_hash,verified_at,approval_hash,approval_json
                ) VALUES ('%s','%s','%s','%s',repeat('3',64),'%s','%s','%s',
                    'j1-change-set-approval-v1','independent-reviewer',repeat('5',64),now(),
                    now()+interval '20 minutes','postgres-j1-change-set-approval-v1',
                    repeat('6',64),now(),repeat('7',64),'{}')
                """.formatted(domainApproval, WORKSPACE_ID, JOURNEY_ID, CHANGE_SET_ID,
                TENANT, PROJECT_ID, SESSION_ID));
        ChangeOperation operation = new ChangeOperation(
                CANDIDATE_ID, ChangeAction.CREATE, "", "approved exact create");
        TestCase candidate = new TestCase(
                CANDIDATE_ID, "req-ac1-positive", "Verify AC-1", TestPriority.HIGH,
                TestKind.POSITIVE, List.of("User exists"),
                List.of(new TestStep(1, "Execute accepted behavior", "Observable result")),
                List.of("AC-1"), List.of(), List.of("j1"));
        String key = RequirementPublicationKey.exact(
                WORKSPACE_ID, JOURNEY_ID, CHANGE_SET_ID, CHANGE_HASH);
        Map<String, Object> document = new LinkedHashMap<>();
        document.put("schemaVersion", "j1-tms-publication-v1");
        document.put("publicationId", publicationId.toString());
        document.put("workspaceId", WORKSPACE_ID.toString());
        document.put("journeyId", JOURNEY_ID.toString());
        document.put("changeSetId", CHANGE_SET_ID.toString());
        document.put("changeSetHash", CHANGE_HASH);
        document.put("changeSetJson", "{}");
        document.put("tenantId", TENANT);
        document.put("projectId", PROJECT_ID.toString());
        document.put("sessionId", SESSION_ID.toString());
        document.put("idempotencyKey", key);
        document.put("operations", List.of(operation));
        document.put("testCases", List.of(candidate));
        String requestJson = mapper.writeValueAsString(document);
        String requestHash = sha256(requestJson);
        try (Connection connection = connection(); PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_requirement_tms_publications(
                    publication_id,workspace_id,journey_id,change_set_id,approval_id,
                    idempotency_key,request_hash,request_json,tenant_id,project_id,session_id,
                    claim_owner,claim_token,claim_until,available_at,attempt_count
                ) VALUES (?,?,?,?,?,?,?,?,?,?,?,'worker',gen_random_uuid(),
                    now()+interval '5 minutes',now(),1)
                """)) {
            statement.setObject(1, publicationId);
            statement.setObject(2, WORKSPACE_ID);
            statement.setObject(3, JOURNEY_ID);
            statement.setObject(4, CHANGE_SET_ID);
            statement.setObject(5, domainApproval);
            statement.setString(6, key);
            statement.setString(7, requestHash);
            statement.setString(8, requestJson);
            statement.setString(9, TENANT);
            statement.setObject(10, PROJECT_ID);
            statement.setObject(11, SESSION_ID);
            statement.executeUpdate();
        }
        return new PublicationRequest(
                publicationId, WORKSPACE_ID, JOURNEY_ID, CHANGE_SET_ID, CHANGE_HASH,
                new Scope(TENANT, PROJECT_ID, SESSION_ID), key, requestHash,
                List.of(operation), List.of(candidate));
    }

    private String localPublish(UUID publicationId, String requestHash) throws SQLException {
        try (Connection connection = connection(); PreparedStatement statement = connection.prepareStatement("""
                SELECT publish_requirement_change_set_to_local_tms(?,?)
                """)) {
            statement.setObject(1, publicationId);
            statement.setString(2, requestHash);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getString(1);
            }
        }
    }

    private DatabaseClient databaseClient() {
        String url = "r2dbc:postgresql://%s:%s@%s:%d/%s".formatted(
                postgres.getUsername(), postgres.getPassword(), postgres.getHost(),
                postgres.getFirstMappedPort(), postgres.getDatabaseName());
        return DatabaseClient.create(ConnectionFactories.get(url));
    }

    private <T> List<T> concurrently(int count, SqlSupplier<T> supplier) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(count);
        CountDownLatch ready = new CountDownLatch(count);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (int index = 0; index < count; index++) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    return supplier.get();
                }));
            }
            ready.await();
            start.countDown();
            List<T> result = new ArrayList<>();
            for (Future<T> future : futures) {
                result.add(future.get());
            }
            return List.copyOf(result);
        } finally {
            executor.shutdownNow();
        }
    }

    private Connection connection() throws SQLException {
        return DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    private void apply(Connection connection, String migration) throws SQLException, IOException {
        try (InputStream input = getClass().getResourceAsStream("/db/migration/" + migration)) {
            if (input == null) throw new IOException("Missing migration " + migration);
            execute(connection, new String(input.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    private void execute(String sql) throws SQLException {
        try (Connection connection = connection()) {
            execute(connection, sql);
        }
    }

    private void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private Object scalar(String sql) throws SQLException {
        try (Connection connection = connection(); Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getObject(1);
        }
    }

    private long count(String table) throws SQLException {
        return number("SELECT count(*) FROM " + table);
    }

    private long number(String sql) throws SQLException {
        return ((Number) scalar(sql)).longValue();
    }

    private String text(String sql) throws SQLException {
        return String.valueOf(scalar(sql));
    }

    private String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    private void assertSqlState(SqlAction action, String state) {
        assertThatThrownBy(action::run)
                .isInstanceOf(SQLException.class)
                .satisfies(error -> assertThat(((SQLException) error).getSQLState()).isEqualTo(state));
    }

    private record PauseRow(UUID pauseId, UUID publicationId, UUID publishTaskId, UUID approvalId) {
    }

    private record WaitRow(String taskStatus, UUID approvalId, String approvalState) {
    }

    private record ResumeRow(String taskStatus, boolean resumedNew) {
    }

    @FunctionalInterface
    private interface SqlSupplier<T> {
        T get() throws Exception;
    }

    @FunctionalInterface
    private interface SqlAction {
        void run() throws Exception;
    }
}
