package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceJourneyTestDataContexts.AllowedEnvironmentContext;
import com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceQaAssistantContextVerifier;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.ArtifactCoordinates;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.CreateCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.InputMode;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.PreparedSource;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;
import io.r2dbc.spi.ConnectionFactories;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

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
import java.util.HexFormat;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceJourneyTestDataContexts.ALLOWED_ENVIRONMENT_VERSION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class J5SecurityContextPostgresTest {

    private static final Duration WAIT = Duration.ofSeconds(30);

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform")
            .withUsername("qa")
            .withPassword("qa");

    @Test
    void captureIsAtomicScopedReplayableAndCanReuseOnlyAnExactVerifiedSource()
            throws Exception {
        AssistantScope scope = new AssistantScope(
                "tenant-j5", UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        UUID boardId = UUID.randomUUID();
        UUID workspaceTaskId = UUID.randomUUID();
        try (Connection connection = connection()) {
            prepareSchema(connection);
            seedWorkspace(connection, scope, boardId, workspaceTaskId);
        }

        ObjectMapper mapper = mapper();
        DatabaseClient database = databaseClient();
        PostgresJ5SecurityContextRepository repository =
                new PostgresJ5SecurityContextRepository(database);
        J5SecurityContextCanonicalizer canonicalizer =
                new J5SecurityContextCanonicalizer(mapper);
        var api = J5SecurityContextApiDtos.create(
                mapper.readTree(J5SecurityContextApiDtosTest.inlineJson()));
        PreparedSource source = canonicalizer.inline(
                api.inlineInput(), Instant.now().minusSeconds(30));
        EnvironmentPayload environment = environment(mapper, scope, "security-sandbox-a");
        CreateCommand command = command(
                scope, "j5-pg-context-1", InputMode.INLINE, null,
                source, environment, "Изолированная среда проверки API");

        var created = repository.create(command).block(WAIT);
        var replay = repository.create(command).block(WAIT);

        assertThat(created).isNotNull();
        assertThat(replay).isEqualTo(created);
        assertThat(created.contextClaims()).hasSize(4);
        var verified = new WorkspaceQaAssistantContextVerifier(database)
                .verify(scope, created.contextClaims()).block(WAIT);
        assertThat(verified).hasSize(4).allMatch(context -> context.evidence().verified());

        CreateCommand reused = command(
                scope, "j5-pg-context-2", InputMode.STORED_SOURCE, created.captureId(),
                source, environment, "Изолированная среда проверки API");
        var reusedView = repository.create(reused).block(WAIT);
        assertThat(reusedView).isNotNull();
        assertThat(reusedView.sourceId()).isEqualTo(created.captureId());
        assertThat(repository.sources(scope).collectList().block(WAIT)).hasSize(2);

        try (Connection connection = connection()) {
            assertThat(count(connection, "agent_j5_security_context_captures")).isEqualTo(2);
            assertThat(countWhere(connection, "agent_task_workspace_execution_artifacts",
                    "run_id = '" + command.runId() + "'")) .isEqualTo(4);
            assertThat(countWhere(connection, "agent_task_workspace_step_receipts",
                    "run_id = '" + command.runId() + "' AND receipt_digest <> "
                            + "encode(digest(convert_to(receipt_json, 'UTF8'), 'sha256'), 'hex')"))
                    .isZero();
            assertThat(countWhere(connection, "agent_task_workspace_evidence_receipts",
                    "run_id = '" + command.runId() + "' AND evidence_kind = 'CONTEXT' "
                            + "AND integrity = 'VERIFIED'")) .isEqualTo(4);
            assertSqlState(() -> execute(connection, """
                    UPDATE agent_j5_security_context_captures
                    SET source_label = 'Подмена'
                    WHERE capture_id = '%s'
                    """.formatted(created.captureId())), "23514");
        }

        AssistantScope wrong = new AssistantScope(
                scope.tenantId(), scope.projectId(), UUID.randomUUID(), scope.workspaceId());
        assertThatThrownBy(() -> repository.find(wrong, created.captureId()).block(WAIT))
                .hasMessageContaining("J5_CONTEXT_CAPTURE_NOT_FOUND_OR_UNVERIFIED");

        CreateCommand conflict = command(
                scope, command.idempotencyKey(), InputMode.INLINE, null,
                source, environment, "Другая разрешённая среда");
        assertThatThrownBy(() -> repository.create(conflict).block(WAIT))
                .hasMessageContaining("idempotency key is bound to different input");

        CreateCommand foreignSource = command(
                scope, "j5-pg-context-3", InputMode.STORED_SOURCE, UUID.randomUUID(),
                source, environment, "Изолированная среда проверки API");
        assertThatThrownBy(() -> repository.create(foreignSource).block(WAIT))
                .hasMessageContaining("stored source is outside scope");
    }

    private CreateCommand command(
            AssistantScope scope,
            String key,
            InputMode mode,
            UUID sourceId,
            PreparedSource source,
            EnvironmentPayload environment,
            String profileLabel
    ) {
        return new CreateCommand(
                UUID.randomUUID(), UUID.randomUUID(),
                coordinates(), coordinates(), coordinates(), coordinates(),
                scope, "security-sandbox-a", profileLabel, true,
                mode, sourceId, source, environment.json(), environment.hash(),
                "qa-user", key);
    }

    private ArtifactCoordinates coordinates() {
        return new ArtifactCoordinates(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID());
    }

    private EnvironmentPayload environment(
            ObjectMapper mapper,
            AssistantScope scope,
            String profileId
    ) throws Exception {
        AllowedEnvironmentContext context = new AllowedEnvironmentContext(
                ALLOWED_ENVIRONMENT_VERSION, profileId, "J5_API_SECURITY_ISOLATED",
                scope.projectId(), Set.of("API_SECURITY"), "c".repeat(64),
                Instant.now().minusSeconds(3_600), Instant.now().plusSeconds(3_600),
                "d".repeat(64));
        String json = mapper.writeValueAsString(context);
        return new EnvironmentPayload(json, sha256(json));
    }

    private ObjectMapper mapper() {
        return new ObjectMapper().findAndRegisterModules()
                .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
                .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    }

    private String sha256(String value) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    private void prepareSchema(Connection connection) throws Exception {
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
        apply(connection, "V387__Create_durable_change_set_context_capture.sql");
        apply(connection, "V406__Create_j5_security_context_capture.sql");
    }

    private void seedWorkspace(
            Connection connection,
            AssistantScope scope,
            UUID boardId,
            UUID taskId
    ) throws SQLException {
        try (PreparedStatement board = connection.prepareStatement("""
                INSERT INTO agent_runtime_task_boards(
                    id, tenant_id, project_id, workspace_id, session_id, name
                ) VALUES (?, ?, ?, ?, ?, 'J5 context board')
                """)) {
            board.setObject(1, boardId);
            board.setString(2, scope.tenantId());
            board.setObject(3, scope.projectId());
            board.setString(4, scope.workspaceId().toString());
            board.setObject(5, scope.sessionId());
            board.executeUpdate();
        }
        try (PreparedStatement task = connection.prepareStatement("""
                INSERT INTO agent_runtime_tasks(
                    id, board_id, status, assigned_agent, capability_profile
                ) VALUES (?, ?, 'SUCCEEDED', 'qa-assistant', 'TASK_WORKER')
                """)) {
            task.setObject(1, taskId);
            task.setObject(2, boardId);
            task.executeUpdate();
        }
        try (PreparedStatement workspace = connection.prepareStatement("""
                INSERT INTO agent_task_workspaces(
                    id, task_board_id, task_id, task_title, status,
                    repo_root, worktree_path, base_ref, branch_name,
                    runtime_mode_id, runtime_mode_fingerprint,
                    runtime_profile_status, runtime_profile_json
                ) VALUES (?, ?, ?, 'J5 context', 'READY', '/repo', '/repo/j5',
                          'HEAD', 'agent/j5-context', 'AGENT_DEFAULT',
                          'profile-v1', 'FROZEN', '{}')
                """)) {
            workspace.setObject(1, scope.workspaceId());
            workspace.setObject(2, boardId);
            workspace.setObject(3, taskId);
            workspace.executeUpdate();
        }
    }

    private DatabaseClient databaseClient() {
        String url = "r2dbc:postgresql://" + postgres.getUsername() + ":"
                + postgres.getPassword() + "@" + postgres.getHost() + ":"
                + postgres.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT)
                + "/" + postgres.getDatabaseName();
        return DatabaseClient.create(ConnectionFactories.get(url));
    }

    private Connection connection() throws SQLException {
        return DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    private void apply(Connection connection, String migration) throws Exception {
        try (InputStream stream = getClass().getClassLoader().getResourceAsStream(
                "db/migration/" + migration)) {
            if (stream == null) throw new IllegalStateException("Missing migration " + migration);
            execute(connection, new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    private void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private long count(Connection connection, String table) throws SQLException {
        return countWhere(connection, table, "TRUE");
    }

    private long countWhere(Connection connection, String table, String where) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(
                     "SELECT COUNT(*) FROM " + table + " WHERE " + where)) {
            result.next();
            return result.getLong(1);
        }
    }

    private void assertSqlState(SqlAction action, String expected) {
        assertThatThrownBy(action::run)
                .isInstanceOf(SQLException.class)
                .extracting(error -> ((SQLException) error).getSQLState())
                .isEqualTo(expected);
    }

    private record EnvironmentPayload(String json, String hash) { }

    @FunctionalInterface
    private interface SqlAction {
        void run() throws SQLException;
    }
}
