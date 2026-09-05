package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import reactor.core.publisher.Mono;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Testcontainers
class QaAssistantStartRunTransactionPostgresTest {

    private static final UUID BOARD_ID = UUID.fromString(
        "42800000-0000-0000-0000-000000000010");
    private static final UUID TASK_ID = UUID.fromString(
        "42800000-0000-0000-0000-000000000011");
    private static final String HASH = "a".repeat(64);
    private static final Duration WAIT = Duration.ofSeconds(30);

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
        .withDatabaseName("qa_agent_platform")
        .withUsername("qa")
        .withPassword("qa");

    @Test
    void finalJournalFailureRollsBackLauncherWritesAndExactRetryCommitsOnce()
        throws Exception {
        AssistantScope scope = QaAssistantTestFixtures.scope();
        try (Connection connection = connection()) {
            execute(connection, "CREATE EXTENSION IF NOT EXISTS pgcrypto");
            apply(connection, "V300__Create_agent_runtime_task_board.sql");
            apply(connection, "V315__Create_agent_task_workspaces.sql");
            apply(connection, "V316__Add_agent_task_workspace_routes.sql");
            apply(connection, "V341__Fence_agent_runtime_task_leases.sql");
            apply(connection, "V358__Version_workspace_route_definitions.sql");
            apply(connection, "V359__Create_durable_workspace_execution.sql");
            execute(connection, "ALTER TABLE agent_task_workspace_checks "
                + "ADD COLUMN IF NOT EXISTS integrity_status VARCHAR(80) NOT NULL "
                + "DEFAULT 'VERIFIED_CURRENT_PATH', "
                + "ADD COLUMN IF NOT EXISTS excluded_from_execution_metrics BOOLEAN "
                + "NOT NULL DEFAULT FALSE");
            apply(connection, "V362__Create_workspace_verification_state_machines.sql");
            apply(connection, "V363__Create_requirement_to_tests_journey.sql");
            apply(connection, "V371__Create_qa_assistant_journal.sql");
            apply(connection, "V375__Bind_qa_assistant_to_workspace_execution.sql");
            apply(connection, "V379__Bind_j1_verified_context_and_change_set_approval.sql");
            seedWorkspace(connection, scope);
        }

        ConnectionFactory connectionFactory = connectionFactory();
        DatabaseClient databaseClient = DatabaseClient.create(connectionFactory);
        PostgresQaAssistantRepository durableRepository =
            new PostgresQaAssistantRepository(databaseClient, QaAssistantTestFixtures.MAPPER);
        FailOnceRunStartedRepository repository =
            new FailOnceRunStartedRepository(durableRepository);
        TransactionalBindingLauncher launcher = new TransactionalBindingLauncher(
            databaseClient, QaAssistantTestFixtures.MAPPER);
        R2dbcTransactionManager transactionManager =
            new R2dbcTransactionManager(connectionFactory);
        QaAssistantService service = service(repository, launcher, transactionManager);

        AssistantSessionSnapshot ready = QaAssistantTestFixtures.ready(
            service, QaIntent.J1_REQUIREMENTS_TO_TESTS);
        StartRunCommand command = QaAssistantTestFixtures.startCommand(
            ready, true, false);

        RuntimeException injected = assertThrows(RuntimeException.class,
            () -> service.startRun(command).block(WAIT));
        assertTrue(hasMessage(injected, "J8_INJECTED_RUN_STARTED_APPEND_FAILURE"));
        assertEquals(2L, count("agent_qa_assistant_journal"));
        assertEquals(0L, count("agent_task_workspace_runs"));
        assertEquals(0L, count("agent_qa_assistant_run_bindings"));

        AssistantSessionSnapshot running = service.startRun(command).block(WAIT);
        assertNotNull(running);
        assertEquals(SessionState.RUNNING, running.state());
        assertEquals(3L, count("agent_qa_assistant_journal"));
        assertEquals(1L, count("agent_task_workspace_runs"));
        assertEquals(1L, count("agent_qa_assistant_run_bindings"));

        AssistantSessionSnapshot replay = service.startRun(command).block(WAIT);
        assertEquals(running, replay);
        assertEquals(2, launcher.attempts.get());
        assertEquals(1L, count("agent_task_workspace_runs"));
        assertEquals(1L, count("agent_qa_assistant_run_bindings"));

        QaAssistantService restarted = service(
            durableRepository, launcher, transactionManager);
        assertEquals(running, restarted.reconnect(scope).block(WAIT));
    }

    private QaAssistantService service(
        QaAssistantRepository repository,
        QaJourneyLauncherPort launcher,
        R2dbcTransactionManager transactionManager
    ) {
        QaIntentCatalog catalog = new QaIntentCatalog();
        return new QaAssistantService(
            repository,
            scope -> Mono.empty(),
            new QaAssistantTestFixtures.FakeContextVerifier(),
            new QaAssistantTestFixtures.FakeApprovalVerifier(),
            launcher,
            new QaAssistantPlanner(catalog),
            new QaAssistantRunVerifier(),
            new QaAssistantTransactionConfiguration()
                .qaAssistantStartRunTransactionBoundary(
                    TransactionalOperator.create(transactionManager))
        );
    }

    private void seedWorkspace(Connection connection, AssistantScope scope) throws SQLException {
        try (PreparedStatement board = connection.prepareStatement("""
            INSERT INTO agent_runtime_task_boards(
                id, tenant_id, project_id, workspace_id, session_id, name
            ) VALUES (?, ?, ?, ?, ?, 'J8 transaction integration')
            """)) {
            board.setObject(1, BOARD_ID);
            board.setString(2, scope.tenantId());
            board.setObject(3, scope.projectId());
            board.setString(4, scope.workspaceId().toString());
            board.setObject(5, scope.sessionId());
            board.executeUpdate();
        }
        try (PreparedStatement task = connection.prepareStatement("""
            INSERT INTO agent_runtime_tasks(id, board_id, status, claim_version)
            VALUES (?, ?, 'SUCCEEDED', 0)
            """)) {
            task.setObject(1, TASK_ID);
            task.setObject(2, BOARD_ID);
            task.executeUpdate();
        }
        try (PreparedStatement workspace = connection.prepareStatement("""
            INSERT INTO agent_task_workspaces(
                id, task_board_id, task_id, status, repo_root, worktree_path,
                base_ref, branch_name, runtime_mode_id, runtime_mode_fingerprint,
                runtime_profile_status, runtime_profile_json
            ) VALUES (?, ?, ?, 'READY', '/repo', '/worktree', 'main',
                'local-operator/j8-transaction', 'safe', 'fingerprint', 'READY', '{}')
            """)) {
            workspace.setObject(1, scope.workspaceId());
            workspace.setObject(2, BOARD_ID);
            workspace.setObject(3, TASK_ID);
            workspace.executeUpdate();
        }
    }

    private long count(String table) throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT COUNT(*) FROM " + table)) {
            assertTrue(result.next());
            return result.getLong(1);
        }
    }

    private boolean hasMessage(Throwable error, String expected) {
        Throwable current = error;
        while (current != null) {
            if (current.getMessage() != null && current.getMessage().contains(expected)) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private ConnectionFactory connectionFactory() {
        String url = "r2dbc:postgresql://" + postgres.getUsername() + ":"
            + postgres.getPassword() + "@" + postgres.getHost() + ":"
            + postgres.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT)
            + "/" + postgres.getDatabaseName();
        return ConnectionFactories.get(url);
    }

    private Connection connection() throws SQLException {
        return DriverManager.getConnection(
            postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    private void apply(Connection connection, String migration) throws Exception {
        try (InputStream stream = getClass().getClassLoader().getResourceAsStream(
            "db/migration/" + migration)) {
            if (stream == null) {
                throw new IllegalStateException("Missing migration " + migration);
            }
            execute(connection, new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    private void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static final class FailOnceRunStartedRepository
        implements QaAssistantRepository {

        private final QaAssistantRepository delegate;
        private final AtomicBoolean failNextRunStarted = new AtomicBoolean(true);

        private FailOnceRunStartedRepository(QaAssistantRepository delegate) {
            this.delegate = Objects.requireNonNull(delegate, "delegate");
        }

        @Override
        public Mono<AssistantSessionSnapshot> append(AssistantSessionSnapshot snapshot) {
            if (snapshot.eventType() == JournalEventType.RUN_STARTED
                && failNextRunStarted.compareAndSet(true, false)) {
                return delegate.append(snapshot)
                    .flatMap(stored -> Mono.error(new IllegalStateException(
                        "J8_INJECTED_RUN_STARTED_APPEND_FAILURE")));
            }
            return delegate.append(snapshot);
        }

        @Override
        public Mono<AssistantSessionSnapshot> latest(UUID sessionId) {
            return delegate.latest(sessionId);
        }

        @Override
        public Mono<AssistantSessionSnapshot> findByIdempotencyKey(
            UUID sessionId,
            String idempotencyKey
        ) {
            return delegate.findByIdempotencyKey(sessionId, idempotencyKey);
        }
    }

    private static final class TransactionalBindingLauncher
        implements QaJourneyLauncherPort {

        private final DatabaseClient databaseClient;
        private final ObjectMapper objectMapper;
        private final AtomicInteger attempts = new AtomicInteger();

        private TransactionalBindingLauncher(
            DatabaseClient databaseClient,
            ObjectMapper objectMapper
        ) {
            this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
            this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        }

        @Override
        public Mono<OfficialRunHandle> start(StartRunRequest request) {
            attempts.incrementAndGet();
            UUID workspaceRunId = stableId("workspace-run:" + request.runId());
            UUID routeId = stableId("route:" + request.runId());
            Instant acceptedAt = request.requestedAt().plusSeconds(1);
            String workspaceKey = "workspace-route:transaction:" + request.runId();
            String stepCodes = write(request.orderedStepCodes());
            String verifiedContext = write(request.verifiedContext());
            String verifiedContextHash = QaAssistantHashing.verifiedContextHash(
                request.verifiedContext());
            String acceptanceHash = QaAssistantTestFixtures.sha(
                "acceptance:" + request.runId());

            Mono<Long> insertRun = databaseClient.sql("""
                    INSERT INTO agent_task_workspace_runs(
                        id, workspace_id, board_id, route_id, route_journey,
                        route_schema_version, route_definition_id,
                        route_definition_version, route_definition_hash,
                        route_snapshot_hash, route_snapshot_json, runtime_mode_id,
                        runtime_mode_fingerprint, runtime_profile_hash,
                        runtime_profile_json, idempotency_key, plan_hash, plan_json,
                        tenant_id, project_id, session_id, created_by
                    ) VALUES (
                        :runId, :workspaceId, :boardId, :routeId,
                        'J1_REQUIREMENTS_TO_TESTS', 1, 'qa-assistant.transaction-test',
                        1, :hash, :hash, '{}', 'safe', 'fingerprint', :hash, '{}',
                        :workspaceKey, :planHash, '{}', :tenantId, :projectId,
                        :sessionId, 'qa-assistant-transaction-test'
                    )
                    """)
                .bind("runId", workspaceRunId)
                .bind("workspaceId", request.scope().workspaceId())
                .bind("boardId", BOARD_ID)
                .bind("routeId", routeId)
                .bind("hash", HASH)
                .bind("workspaceKey", workspaceKey)
                .bind("planHash", request.binding().planHash())
                .bind("tenantId", request.scope().tenantId())
                .bind("projectId", request.scope().projectId())
                .bind("sessionId", request.scope().sessionId())
                .fetch().rowsUpdated();

            Mono<Long> insertBinding = databaseClient.sql("""
                    INSERT INTO agent_qa_assistant_run_bindings(
                        assistant_run_id, workspace_run_id, workspace_id,
                        tenant_id, project_id, session_id, idempotency_key,
                        scope_hash, intent, plan_hash, approval_hash, step_set_hash,
                        binding_hash, ordered_step_codes_json,
                        verified_context_json, verified_context_hash, acceptance_hash,
                        requested_at, accepted_at
                    ) VALUES (
                        :assistantRunId, :workspaceRunId, :workspaceId,
                        :tenantId, :projectId, :sessionId, :idempotencyKey,
                        :scopeHash, :intent, :planHash, :approvalHash, :stepSetHash,
                        :bindingHash, :stepCodes,
                        :verifiedContext, :verifiedContextHash, :acceptanceHash,
                        :requestedAt, :acceptedAt
                    )
                    """)
                .bind("assistantRunId", request.runId())
                .bind("workspaceRunId", workspaceRunId)
                .bind("workspaceId", request.scope().workspaceId())
                .bind("tenantId", request.scope().tenantId())
                .bind("projectId", request.scope().projectId())
                .bind("sessionId", request.scope().sessionId())
                .bind("idempotencyKey", request.idempotencyKey())
                .bind("scopeHash", request.binding().scopeHash())
                .bind("intent", request.binding().intent().name())
                .bind("planHash", request.binding().planHash())
                .bind("approvalHash", request.binding().approvalHash())
                .bind("stepSetHash", request.binding().stepSetHash())
                .bind("bindingHash", request.binding().bindingHash())
                .bind("stepCodes", stepCodes)
                .bind("verifiedContext", verifiedContext)
                .bind("verifiedContextHash", verifiedContextHash)
                .bind("acceptanceHash", acceptanceHash)
                .bind("requestedAt", request.requestedAt())
                .bind("acceptedAt", acceptedAt)
                .fetch().rowsUpdated();

            EvidenceRef acceptedEvidence = new EvidenceRef(
                stableId("accepted:" + request.runId()),
                request.scope().scopeHash(),
                EvidenceKind.RUN_ACCEPTED,
                request.binding().bindingHash(),
                EvidenceIntegrity.VERIFIED,
                "transaction-test",
                workspaceRunId.toString(),
                acceptedAt
            );
            OfficialRunHandle handle = new OfficialRunHandle(
                "transaction-test", workspaceRunId.toString(),
                request.binding().bindingHash(), acceptedEvidence, acceptedAt);
            return insertRun
                .flatMap(rows -> rows == 1L
                    ? insertBinding
                    : Mono.error(new IllegalStateException(
                    "J8_TRANSACTION_TEST_WORKSPACE_RUN_NOT_INSERTED")))
                .flatMap(rows -> rows == 1L
                    ? Mono.just(handle)
                    : Mono.error(new IllegalStateException(
                    "J8_TRANSACTION_TEST_BINDING_NOT_INSERTED")));
        }

        @Override
        public Mono<OfficialRunProgressClaim> fetchOfficialProgress(
            OfficialRunHandle handle
        ) {
            return Mono.error(new UnsupportedOperationException(
                "Progress is outside the start transaction test"));
        }

        private String write(Object value) {
            try {
                return objectMapper.writeValueAsString(value);
            } catch (JsonProcessingException error) {
                throw new IllegalStateException("Cannot encode transaction test value", error);
            }
        }

        private UUID stableId(String value) {
            return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8));
        }
    }
}
