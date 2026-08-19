package com.svedentsov.qa.orchestration.runtime.source;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.chat.domain.ChatSessionService;
import com.svedentsov.qa.chat.domain.model.ChatSession;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.shared.security.RequestIdentity;
import io.r2dbc.postgresql.PostgresqlConnectionConfiguration;
import io.r2dbc.postgresql.PostgresqlConnectionFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Testcontainers(disabledWithoutDocker = true)
class AcceptedTurnBindingPostgresIntegrationTest {

    private static final String V321 = "/db/migration/V321__Create_agent_source_registry.sql";
    private static final String V322 = "/db/migration/V322__Create_agent_source_ingestion_outbox.sql";
    private static final String V323 = "/db/migration/V323__Create_agent_source_legacy_origin_lineage.sql";
    private static final String V326 = "/db/migration/V326__Create_agent_source_file_upload_receipts.sql";
    private static final String V328 = "/db/migration/V328__Create_agent_chat_branches_and_binding_guards.sql";
    private static final Duration TIMEOUT = Duration.ofSeconds(20);
    private static final RequestIdentity ALICE = new RequestIdentity(
            "alice@example.test", "alice-id", List.of(), List.of(), List.of(), List.of()
    );

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform")
            .withUsername("qa")
            .withPassword("qa");

    private static DatabaseClient database;
    private static TransactionalOperator transactions;

    @BeforeAll
    static void migrate() throws SQLException {
        try (Connection connection = jdbcConnection()) {
            execute(connection, "CREATE EXTENSION IF NOT EXISTS pgcrypto");
            execute(connection, """
                    CREATE TABLE chat_sessions(
                        session_id UUID PRIMARY KEY,
                        user_name VARCHAR(255) NOT NULL
                    )
                    """);
            execute(connection, """
                    CREATE TABLE chat_messages(
                        id UUID PRIMARY KEY,
                        session_id UUID NOT NULL REFERENCES chat_sessions(session_id) ON DELETE CASCADE,
                        role VARCHAR(50) NOT NULL
                    )
                    """);
            applyMigration(connection, V321);
            applyMigration(connection, V322);
            applyMigration(connection, V323);
            applyMigration(connection, V326);
            applyMigration(connection, V328);
            createCurrentAclProjection(connection);
        }

        PostgresqlConnectionFactory factory = new PostgresqlConnectionFactory(
                PostgresqlConnectionConfiguration.builder()
                        .host(postgres.getHost())
                        .port(postgres.getFirstMappedPort())
                        .database(postgres.getDatabaseName())
                        .username(postgres.getUsername())
                        .password(postgres.getPassword())
                        .build()
        );
        database = DatabaseClient.create(factory);
        transactions = TransactionalOperator.create(new R2dbcTransactionManager(factory));
    }

    private static void createCurrentAclProjection(Connection connection) throws SQLException {
        execute(connection, """
                CREATE TABLE agent_source_grants (
                    source_id UUID NOT NULL,
                    grantee_user_id UUID NOT NULL,
                    permission VARCHAR(16) NOT NULL,
                    revoked_at TIMESTAMPTZ
                )
                """);
        execute(connection, """
                CREATE TABLE knowledge_space_memberships (
                    space_id UUID NOT NULL,
                    user_id UUID NOT NULL,
                    permission VARCHAR(16) NOT NULL,
                    revoked_at TIMESTAMPTZ
                )
                """);
        execute(connection, """
                CREATE FUNCTION agent_source_effective_reader_ids(requested_source_id UUID)
                RETURNS JSONB
                LANGUAGE sql
                STABLE
                AS $$
                    SELECT COALESCE(
                        jsonb_agg(reader.user_id::TEXT ORDER BY reader.user_id),
                        '[]'::JSONB
                    )
                    FROM (
                        SELECT grant_row.grantee_user_id AS user_id
                        FROM agent_source_grants grant_row
                        WHERE grant_row.source_id = requested_source_id
                          AND grant_row.permission = 'READ'
                          AND grant_row.revoked_at IS NULL
                        UNION
                        SELECT membership.user_id
                        FROM agent_sources source
                        JOIN knowledge_space_memberships membership
                          ON membership.space_id = source.space_id
                         AND membership.permission = 'READ'
                         AND membership.revoked_at IS NULL
                        WHERE source.source_id = requested_source_id
                          AND source.deleted_at IS NULL
                    ) reader
                $$
                """);
    }

    @Test
    void explicitTurnThirtyFollowUpsReloadAndV1ToV2RemainPinnedAndReproducible() {
        UUID session = UUID.randomUUID();
        UUID branch = AgentRuntimeCorrelationIds.defaultBranchIdForSession(session);
        UUID file = UUID.randomUUID();
        UUID source = UUID.randomUUID();
        UUID version1 = UUID.randomUUID();
        UUID turn1 = UUID.randomUUID();
        seedSession(session);
        UUID databaseBranch = database.sql("SELECT agent_default_branch_id(:session) AS branch_id")
                .bind("session", session)
                .map((row, metadata) -> row.get("branch_id", UUID.class))
                .one()
                .block(TIMEOUT);
        assertThat(databaseBranch).isEqualTo(branch);
        seedVersion(file, source, version1, 1, null, true);
        seedUserTurn(session, turn1);

        AcceptedTurnSourceBindingService service = service();
        AcceptedTurnSourceContext first = bind(service, session, branch, turn1, List.of(file));
        assertThat(first.sourceHandles()).singleElement().satisfies(handle -> {
            assertThat(handle.sourceId()).isEqualTo(source);
            assertThat(handle.versionId()).isEqualTo(version1);
            assertThat(handle.status()).isEqualTo(SourceLifecycleStatus.READY);
        });

        UUID regenerationTurn = null;
        for (int index = 1; index <= 30; index++) {
            UUID followUpTurn = UUID.randomUUID();
            seedUserTurn(session, followUpTurn);
            if (index == 15) {
                regenerationTurn = followUpTurn;
            }
            if (index % 5 == 0) {
                // Recreate repository/service to prove that continuity is database state, not a
                // singleton cache. This is the service-level equivalent of reload/restart.
                service = service();
            }
            AcceptedTurnSourceContext inherited = bind(service, session, branch, followUpTurn, List.of());
            assertThat(inherited.fileIds()).containsExactly(file);
            assertThat(inherited.sourceHandles()).singleElement()
                    .satisfies(handle -> assertThat(handle.versionId()).isEqualTo(version1));
        }

        assertThat(count("""
                SELECT count(*) FROM agent_session_artifact_bindings
                WHERE session_id = '%s' AND branch_id = '%s'
                """.formatted(session, branch))).isEqualTo(31);
        assertThat(count("""
                SELECT count(*) FROM agent_session_artifact_bindings
                WHERE session_id = '%s' AND binding_type = 'INHERITED'
                """.formatted(session))).isEqualTo(30);
        assertThat(count("""
                SELECT count(DISTINCT version_id) FROM agent_session_artifact_bindings
                WHERE session_id = '%s'
                """.formatted(session))).isEqualTo(1);

        UUID version2 = UUID.randomUUID();
        seedVersion(file, source, version2, 2, version1, false);

        UUID stillPinnedTurn = UUID.randomUUID();
        seedUserTurn(session, stillPinnedTurn);
        AcceptedTurnSourceContext inheritedAfterUpload = bind(
                service(), session, branch, stillPinnedTurn, List.of()
        );
        assertThat(inheritedAfterUpload.sourceHandles()).singleElement()
                .satisfies(handle -> assertThat(handle.versionId()).isEqualTo(version1));

        UUID explicitV2Turn = UUID.randomUUID();
        seedUserTurn(session, explicitV2Turn);
        AcceptedTurnSourceContext explicitV2 = bind(
                service(), session, branch, explicitV2Turn, List.of(file)
        );
        assertThat(explicitV2.sourceHandles()).singleElement()
                .satisfies(handle -> assertThat(handle.versionId()).isEqualTo(version2));

        long beforeRegeneration = count("""
                SELECT count(*) FROM agent_session_artifact_bindings WHERE session_id = '%s'
                """.formatted(session));
        AcceptedTurnSourceContext regenerated = bind(
                service(), session, branch, regenerationTurn, List.of()
        );
        assertThat(regenerated.sourceHandles()).singleElement()
                .satisfies(handle -> assertThat(handle.versionId()).isEqualTo(version1));
        assertThat(count("""
                SELECT count(*) FROM agent_session_artifact_bindings WHERE session_id = '%s'
                """.formatted(session))).isEqualTo(beforeRegeneration);

        assertThat(count("""
                SELECT count(*)
                FROM agent_session_artifact_binding_origins binding_origin
                JOIN agent_session_artifact_bindings binding USING (binding_id)
                WHERE binding.session_id = '%s' AND binding.version_id = '%s'
                """.formatted(session, version1))).isGreaterThanOrEqualTo(32);
    }

    @Test
    void databaseRejectsCrossSessionTurnClientBranchAndAssistantForkPoint() throws SQLException {
        UUID sessionA = UUID.randomUUID();
        UUID sessionB = UUID.randomUUID();
        UUID userA = UUID.randomUUID();
        UUID userB = UUID.randomUUID();
        UUID assistantA = UUID.randomUUID();
        UUID file = UUID.randomUUID();
        UUID source = UUID.randomUUID();
        UUID version = UUID.randomUUID();
        seedSession(sessionA);
        seedSession(sessionB);
        seedUserTurn(sessionA, userA);
        seedUserTurn(sessionB, userB);
        sql("INSERT INTO chat_messages(id, session_id, role) VALUES ('%s', '%s', 'ASSISTANT')"
                .formatted(assistantA, sessionA));
        seedVersion(file, source, version, 1, null, true);

        UUID branchA = AgentRuntimeCorrelationIds.defaultBranchIdForSession(sessionA);
        bind(service(), sessionA, branchA, userA, List.of(file));
        UUID arbitrary = UUID.randomUUID();

        try (Connection connection = jdbcConnection()) {
            assertThatThrownBy(() -> execute(connection, """
                    INSERT INTO agent_chat_branches(
                        branch_id, session_id, branch_kind, active, created_by
                    ) VALUES ('%s', '%s', 'DEFAULT', TRUE, 'client')
                    """.formatted(arbitrary, sessionA)))
                    .isInstanceOf(SQLException.class);

            assertThatThrownBy(() -> execute(connection, """
                    INSERT INTO agent_chat_branches(
                        branch_id, session_id, branch_kind, parent_branch_id,
                        fork_point_turn_id, active, created_by
                    ) VALUES ('%s', '%s', 'FORK', '%s', '%s', TRUE, 'server')
                    """.formatted(UUID.randomUUID(), sessionA, branchA, assistantA)))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("fork point must be an accepted USER");

            assertThatThrownBy(() -> execute(connection, """
                    INSERT INTO agent_session_artifact_bindings(
                        binding_id, session_id, branch_id, turn_id, source_id, version_id,
                        owner_id, access_scope, binding_type, alias_at_bind_time,
                        bound_by, bound_by_actor_id, active
                    ) VALUES (
                        '%s', '%s', '%s', '%s', '%s', '%s',
                        'alice-id', 'OWNER', 'EXPLICIT', 'cross-session.txt',
                        'USER', 'alice-id', TRUE
                    )
                    """.formatted(
                    UUID.randomUUID(), sessionA, branchA, userB, source, version
            )))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("accepted USER message in the same session");
        }
    }

    @Test
    void databaseRejectsMutationOfPinnedBindingIdentityAndAllowsLifecycleOnlyUpdates() throws SQLException {
        UUID session = UUID.randomUUID();
        UUID turn = UUID.randomUUID();
        UUID file = UUID.randomUUID();
        UUID source = UUID.randomUUID();
        UUID version = UUID.randomUUID();
        UUID branch = AgentRuntimeCorrelationIds.defaultBranchIdForSession(session);
        seedSession(session);
        seedUserTurn(session, turn);
        seedVersion(file, source, version, 1, null, true);
        bind(service(), session, branch, turn, List.of(file));

        UUID binding = queryUuid("""
                SELECT binding_id
                FROM agent_session_artifact_bindings
                WHERE session_id = '%s' AND turn_id = '%s'
                """.formatted(session, turn));

        try (Connection connection = jdbcConnection()) {
            assertThatThrownBy(() -> execute(connection, """
                    UPDATE agent_session_artifact_bindings
                    SET version_id = '%s'
                    WHERE binding_id = '%s'
                    """.formatted(UUID.randomUUID(), binding)))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("binding identity, coordinates, ACL snapshot and provenance are immutable");

            assertThatThrownBy(() -> execute(connection, """
                    UPDATE agent_session_artifact_bindings
                    SET alias_at_bind_time = 'forged.txt'
                    WHERE binding_id = '%s'
                    """.formatted(binding)))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("binding identity, coordinates, ACL snapshot and provenance are immutable");

            execute(connection, """
                    UPDATE agent_session_artifact_bindings
                    SET active = FALSE,
                        last_used_at = now(),
                        deactivated_at = now()
                    WHERE binding_id = '%s'
                    """.formatted(binding));
        }

        assertThat(count("""
                SELECT count(*) FROM agent_session_artifact_bindings
                WHERE binding_id = '%s' AND active = FALSE AND deactivated_at IS NOT NULL
                """.formatted(binding))).isEqualTo(1);
    }

    @Test
    void uploadBeforeWorkerKeepsUserAndBindingThenSamePinnedVersionBecomesReady() {
        UUID session = UUID.randomUUID();
        UUID branch = AgentRuntimeCorrelationIds.defaultBranchIdForSession(session);
        UUID file = UUID.randomUUID();
        UUID source = UUID.randomUUID();
        UUID version = UUID.randomUUID();
        UUID firstTurn = UUID.randomUUID();
        seedSession(session);
        seedVersion(file, source, version, 1, null, true, "UPLOADED");
        seedUserTurn(session, firstTurn);

        AcceptedTurnSourceContext uploaded = bind(service(), session, branch, firstTurn, List.of(file));
        assertThat(uploaded.sourceHandles()).singleElement().satisfies(handle -> {
            assertThat(handle.versionId()).isEqualTo(version);
            assertThat(handle.status()).isEqualTo(SourceLifecycleStatus.UPLOADED);
        });
        assertThat(uploaded.runtimeReadinessFailure().internalCode())
                .isEqualTo(SourceFailureCode.SOURCE_NOT_READY);
        assertThat(count("SELECT count(*) FROM chat_messages WHERE id = '%s'".formatted(firstTurn)))
                .isEqualTo(1);
        assertThat(count("""
                SELECT count(*) FROM agent_session_artifact_bindings
                WHERE turn_id = '%s' AND version_id = '%s'
                """.formatted(firstTurn, version))).isEqualTo(1);

        sql("""
                UPDATE agent_source_versions
                SET status = 'EXTRACTING', updated_at = now()
                WHERE version_id = '%s'
                """.formatted(version));
        sql("""
                UPDATE agent_source_versions
                SET status = 'INDEXING', updated_at = now()
                WHERE version_id = '%s'
                """.formatted(version));
        sql("""
                UPDATE agent_source_versions
                SET status = 'READY', ready_at = now(), updated_at = now()
                WHERE version_id = '%s'
                """.formatted(version));

        UUID followUp = UUID.randomUUID();
        seedUserTurn(session, followUp);
        AcceptedTurnSourceContext ready = bind(service(), session, branch, followUp, List.of());
        assertThat(ready.sourceHandles()).singleElement().satisfies(handle -> {
            assertThat(handle.versionId()).isEqualTo(version);
            assertThat(handle.status()).isEqualTo(SourceLifecycleStatus.READY);
        });
        assertThat(ready.runtimeReadinessFailure()).isNull();
    }

    private static AcceptedTurnSourceBindingService service() {
        SourceRegistryRepository repository = new SourceRegistryRepository(database, new ObjectMapper());
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setSourceRegistryEnabled(true);
        ChatSessionService sessions = mock(ChatSessionService.class);
        when(sessions.findAndVerifyOwnership(any())).thenAnswer(invocation -> MonoSession.of(invocation.getArgument(0)));
        return new AcceptedTurnSourceBindingService(repository, properties, sessions);
    }

    private static AcceptedTurnSourceContext bind(
            AcceptedTurnSourceBindingService service,
            UUID session,
            UUID branch,
            UUID turn,
            List<UUID> files
    ) {
        return service.bindAcceptedTurn(session, branch, turn, files, List.of())
                .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, ALICE))
                .as(transactions::transactional)
                .block(TIMEOUT);
    }

    private static void seedSession(UUID session) {
        sql("INSERT INTO chat_sessions(session_id, user_name) VALUES ('%s', 'alice@example.test')"
                .formatted(session));
    }

    private static void seedUserTurn(UUID session, UUID turn) {
        sql("INSERT INTO chat_messages(id, session_id, role) VALUES ('%s', '%s', 'USER')"
                .formatted(turn, session));
    }

    private static void seedVersion(
            UUID file,
            UUID source,
            UUID version,
            int number,
            UUID previousVersion,
            boolean createSource
    ) {
        seedVersion(file, source, version, number, previousVersion, createSource, "READY");
    }

    private static void seedVersion(
            UUID file,
            UUID source,
            UUID version,
            int number,
            UUID previousVersion,
            boolean createSource,
            String status
    ) {
        UUID run = UUID.randomUUID();
        if (createSource) {
            sql("""
                    INSERT INTO agent_sources(
                        source_id, owner_id, access_scope, display_name, normalized_name, aliases
                    ) VALUES ('%s', 'alice-id', 'OWNER', 'continuity.txt', 'continuity.txt', '[]')
                    """.formatted(source));
        }
        sql("""
                INSERT INTO agent_source_versions(
                    version_id, source_id, version_number, content_hash, content_hash_algorithm,
                    storage_uri, mime_type, content_size_bytes, status, ready_at
                ) VALUES (
                    '%s', '%s', %d, '%s', 'SHA-256', 'file:///fixtures/%s',
                    'text/plain', 42, '%s', %s
                )
                """.formatted(
                version,
                source,
                number,
                Integer.toHexString(number).repeat(64).substring(0, 64),
                version,
                status,
                "READY".equals(status) ? "now()" : "NULL"
        ));
        sql("""
                INSERT INTO agent_source_backfill_runs(run_id, run_key)
                VALUES ('%s', 'binding-%s')
                """.formatted(run, run));
        if (createSource) {
            sql("""
                    INSERT INTO agent_source_legacy_origins(
                        origin_type, origin_id, source_id,
                        canonical_origin_type, canonical_origin_id,
                        relation_type, state, last_observed_content_hash, last_version_id
                    ) VALUES (
                        'FILE_METADATA', '%s', '%s', 'FILE_METADATA', '%s',
                        'CANONICAL', 'MIGRATED', '%s', '%s'
                    )
                    """.formatted(
                    file, source, file,
                    Integer.toHexString(number).repeat(64).substring(0, 64), version
            ));
        }
        sql("""
                INSERT INTO agent_source_legacy_version_lineage(
                    origin_type, origin_id, source_id, version_id, previous_version_id,
                    version_number, content_hash, storage_uri, raw_size_bytes, backfill_run_id
                ) VALUES (
                    'FILE_METADATA', '%s', '%s', '%s', %s, %d, '%s',
                    'file:///fixtures/%s', 42, '%s'
                )
                """.formatted(
                file,
                source,
                version,
                previousVersion == null ? "NULL" : "'" + previousVersion + "'",
                number,
                Integer.toHexString(number).repeat(64).substring(0, 64),
                version,
                run
        ));
        sql("""
                UPDATE agent_sources
                SET current_version_id = '%s', updated_at = now()
                WHERE source_id = '%s'
                """.formatted(version, source));
        sql("""
                UPDATE agent_source_legacy_origins
                SET last_version_id = '%s',
                    last_observed_content_hash = '%s',
                    updated_at = now()
                WHERE origin_type = 'FILE_METADATA' AND origin_id = '%s'
                """.formatted(
                version,
                Integer.toHexString(number).repeat(64).substring(0, 64),
                file
        ));
    }

    private static long count(String query) {
        Long value = database.sql(query)
                .map((row, metadata) -> row.get(0, Long.class))
                .one()
                .block(TIMEOUT);
        return value == null ? 0 : value;
    }

    private static UUID queryUuid(String query) {
        return database.sql(query)
                .map((row, metadata) -> row.get(0, UUID.class))
                .one()
                .block(TIMEOUT);
    }

    private static void sql(String statement) {
        database.sql(statement).then().block(TIMEOUT);
    }

    private static Connection jdbcConnection() throws SQLException {
        return DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    private static void applyMigration(Connection connection, String resource) throws SQLException {
        execute(connection, readResource(resource));
    }

    private static String readResource(String resource) {
        try (InputStream stream = AcceptedTurnBindingPostgresIntegrationTest.class.getResourceAsStream(resource)) {
            if (stream == null) {
                throw new IllegalStateException("Missing migration resource " + resource);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException error) {
            throw new IllegalStateException("Could not read migration " + resource, error);
        }
    }

    private static void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static final class MonoSession {
        private MonoSession() {
        }

        static reactor.core.publisher.Mono<ChatSession> of(UUID sessionId) {
            return reactor.core.publisher.Mono.just(ChatSession.builder()
                    .sessionId(sessionId)
                    .userName(ALICE.username())
                    .build());
        }
    }
}
