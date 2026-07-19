package com.svedentsov.qa.orchestration.runtime.source.ingestion.backfill;

import com.svedentsov.qa.orchestration.runtime.source.SourceFailureCode;
import io.r2dbc.postgresql.PostgresqlConnectionConfiguration;
import io.r2dbc.postgresql.PostgresqlConnectionFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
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
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers(disabledWithoutDocker = true)
class LegacyAttachmentBindingReconcilerPostgresTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(30);
    private static final UUID FILE = UUID.fromString("00000000-0000-0000-0000-000000001001");
    private static final UUID OTHER_OWNER_FILE = UUID.fromString("00000000-0000-0000-0000-000000001002");
    private static final UUID SAME_OWNER_OTHER_FILE = UUID.fromString("00000000-0000-0000-0000-000000001003");

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("legacy_attachment_bindings")
            .withUsername("qa")
            .withPassword("qa");

    private DatabaseClient database;

    @BeforeAll
    static void migrate() throws SQLException {
        try (Connection connection = connection()) {
            execute(connection, "CREATE EXTENSION IF NOT EXISTS pgcrypto");
            execute(connection, """
                    CREATE TABLE chat_sessions(
                        session_id UUID PRIMARY KEY,
                        user_name VARCHAR(255) NOT NULL,
                        created_at TIMESTAMPTZ NOT NULL,
                        updated_at TIMESTAMPTZ NOT NULL
                    )
                    """);
            execute(connection, """
                    CREATE TABLE chat_messages(
                        id UUID PRIMARY KEY,
                        session_id UUID NOT NULL REFERENCES chat_sessions(session_id) ON DELETE CASCADE,
                        role VARCHAR(50) NOT NULL,
                        content TEXT NOT NULL,
                        parent_id UUID,
                        attachments JSONB,
                        created_at TIMESTAMPTZ NOT NULL
                    )
                    """);
            execute(connection, """
                    CREATE TABLE file_metadata(
                        id UUID PRIMARY KEY,
                        user_name VARCHAR(255) NOT NULL,
                        file_name VARCHAR(255) NOT NULL,
                        file_path VARCHAR(1024) NOT NULL,
                        mime_type VARCHAR(100) NOT NULL,
                        file_size BIGINT NOT NULL,
                        created_at TIMESTAMPTZ NOT NULL,
                        updated_at TIMESTAMPTZ NOT NULL,
                        project_id UUID,
                        space_id UUID
                    )
                    """);
            execute(connection, """
                    CREATE TABLE knowledge_pages(
                        id UUID PRIMARY KEY,
                        title VARCHAR(255) NOT NULL,
                        content TEXT NOT NULL,
                        source_file_id UUID,
                        created_at TIMESTAMPTZ NOT NULL,
                        updated_at TIMESTAMPTZ NOT NULL
                    )
                    """);
            applyMigration(connection, "/db/migration/V321__Create_agent_source_registry.sql");
            applyMigration(connection, "/db/migration/V322__Create_agent_source_ingestion_outbox.sql");
            applyMigration(connection, "/db/migration/V323__Create_agent_source_legacy_origin_lineage.sql");
            execute(connection, """
                    CREATE TABLE agent_source_file_upload_receipts(
                        source_id UUID NOT NULL,
                        version_id UUID NOT NULL,
                        file_id UUID,
                        knowledge_page_id UUID
                    )
                    """);
            applyMigration(connection, "/db/migration/V328__Create_agent_chat_branches_and_binding_guards.sql");
            applyMigration(connection, "/db/migration/V331__Persist_agent_chat_branch_turn_lineage.sql");
        }
    }

    @BeforeEach
    void setUp() throws SQLException {
        try (Connection connection = connection()) {
            execute(connection, """
                    TRUNCATE agent_session_artifact_binding_origins,
                             agent_session_artifact_bindings,
                             agent_source_file_upload_receipts,
                             agent_source_legacy_version_lineage,
                             agent_source_legacy_origins,
                             agent_source_ingestion_outbox,
                             agent_source_backfill_runs,
                             agent_source_versions,
                             agent_sources,
                             agent_chat_branches,
                             chat_messages,
                             knowledge_pages,
                             file_metadata,
                             chat_sessions CASCADE
                    """);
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
    }

    @Test
    void liveAttachmentShapeCreatesExactAuditRowsAndOnlyLatestTurnIsActiveAcrossRestart() throws SQLException {
        UUID session = UUID.randomUUID();
        UUID firstTurn = UUID.randomUUID();
        UUID secondTurn = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        Instant now = Instant.parse("2026-07-10T08:00:00Z");
        try (Connection connection = connection()) {
            insertSession(connection, session, "owner-a", now);
            insertFile(connection, FILE, "owner-a", "guide.txt", now);
            insertFile(connection, OTHER_OWNER_FILE, "owner-b", "foreign.txt", now);
            insertFile(connection, SAME_OWNER_OTHER_FILE, "owner-a", "other.txt", now);
            insertUserTurn(connection, firstTurn, session, now.plusSeconds(1), """
                    [
                      {"id":"%s","name":"guide.txt","type":"FILE"},
                      {"id":"not-a-uuid","name":"broken","type":"FILE"},
                      {"id":"%s","name":"foreign.txt","type":"FILE"},
                      {"id":"%s","name":"page","type":"KNOWLEDGE"}
                    ]
                    """.formatted(FILE, OTHER_OWNER_FILE, UUID.randomUUID()));
            insertUserTurn(connection, secondTurn, session, now.plusSeconds(2), """
                    [{"id":"%s","name":"guide.txt","type":"FILE"}]
                    """.formatted(FILE));
            execute(connection, """
                    INSERT INTO agent_source_backfill_runs(run_id, run_key)
                    VALUES ('%s', 'attachment-live-shape')
                    """.formatted(runId));
        }

        LegacyFileRecord file = new LegacyFileRecord(
                FILE, "owner-a", "guide.txt", "/legacy/guide.txt", "text/plain", 12,
                now, now, null, null
        );
        LegacyRawArtifact raw = new LegacyRawArtifact(
                "/legacy/guide.txt", "file:///durable/guide.txt", 12, "a".repeat(64)
        );
        DatabaseLegacySourceBackfillPersistence persistence = new DatabaseLegacySourceBackfillPersistence(
                database,
                new LegacyAttachmentBindingReconciler(database)
        );

        LegacyFileBackfillOutcome first = persistence.migrateVerifiedRaw(file, raw, List.of(), runId)
                .block(TIMEOUT);

        assertThat(first).isNotNull();
        assertThat(first.reconciledBindings()).isEqualTo(2);
        assertThat(first.counterDelta().reconciled()).isEqualTo(2);
        assertThat(count("agent_session_artifact_bindings")).isEqualTo(2);
        assertThat(count("agent_session_artifact_binding_origins")).isEqualTo(2);
        assertThat(longValue("""
                SELECT count(*) FROM agent_session_artifact_bindings WHERE active
                """)).isEqualTo(1);
        assertThat(uuidValue("""
                SELECT turn_id FROM agent_session_artifact_bindings WHERE active
                """)).isEqualTo(secondTurn);
        assertThat(longValue("""
                SELECT count(*)
                  FROM agent_session_artifact_bindings binding
                  JOIN agent_session_artifact_binding_origins origin
                    ON origin.binding_id = binding.binding_id
                 WHERE binding.owner_id = 'owner-a'
                   AND origin.origin_type = 'FILE_METADATA'
                   AND origin.origin_id = '%s'
                """.formatted(FILE))).isEqualTo(2);

        DatabaseLegacySourceBackfillPersistence restarted = new DatabaseLegacySourceBackfillPersistence(
                database,
                new LegacyAttachmentBindingReconciler(database)
        );
        LegacyFileBackfillOutcome replay = restarted.migrateVerifiedRaw(file, raw, List.of(), runId)
                .block(TIMEOUT);
        assertThat(replay).isNotNull();
        assertThat(replay.versionId()).isEqualTo(first.versionId());
        assertThat(replay.reconciledBindings()).isEqualTo(2);
        assertThat(count("agent_session_artifact_bindings")).isEqualTo(2);
        assertThat(count("agent_session_artifact_binding_origins")).isEqualTo(2);

        UUID thirdTurn = UUID.randomUUID();
        try (Connection connection = connection()) {
            insertUserTurn(connection, thirdTurn, session, now.plusSeconds(3), """
                    [
                      {"id":"%s","name":"guide.txt","type":"FILE"},
                      {"id":"%s","name":"other.txt","type":"FILE"}
                    ]
                    """.formatted(FILE, SAME_OWNER_OTHER_FILE));
        }
        LegacyFileBackfillOutcome afterNewTurn = restarted.migrateVerifiedRaw(file, raw, List.of(), runId)
                .block(TIMEOUT);
        assertThat(afterNewTurn).isNotNull();
        assertThat(afterNewTurn.reconciledBindings()).isEqualTo(3);
        assertThat(count("agent_session_artifact_bindings")).isEqualTo(3);
        assertThat(uuidValue("SELECT turn_id FROM agent_session_artifact_bindings WHERE active"))
                .isEqualTo(thirdTurn);
    }

    @Test
    void quarantinedRawNeverFabricatesAttachmentBindingOrVersion() throws SQLException {
        UUID session = UUID.randomUUID();
        UUID turn = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        Instant now = Instant.parse("2026-07-10T09:00:00Z");
        try (Connection connection = connection()) {
            insertSession(connection, session, "owner-a", now);
            insertFile(connection, FILE, "owner-a", "missing.txt", now);
            insertUserTurn(connection, turn, session, now.plusSeconds(1), """
                    [{"id":"%s","name":"missing.txt","type":"FILE"}]
                    """.formatted(FILE));
            execute(connection, """
                    INSERT INTO agent_source_backfill_runs(run_id, run_key)
                    VALUES ('%s', 'attachment-quarantine')
                    """.formatted(runId));
        }
        DatabaseLegacySourceBackfillPersistence persistence = new DatabaseLegacySourceBackfillPersistence(
                database,
                new LegacyAttachmentBindingReconciler(database)
        );
        LegacyFileRecord file = new LegacyFileRecord(
                FILE, "owner-a", "missing.txt", "/legacy/missing.txt", "text/plain", 12,
                now, now, null, null
        );

        LegacyFileBackfillOutcome outcome = persistence.quarantine(
                file, List.of(), runId, SourceFailureCode.SOURCE_GONE, "raw missing"
        ).block(TIMEOUT);

        assertThat(outcome).isNotNull();
        assertThat(outcome.quarantined()).isTrue();
        assertThat(outcome.versionId()).isNull();
        assertThat(outcome.reconciledBindings()).isZero();
        assertThat(count("agent_source_versions")).isZero();
        assertThat(count("agent_session_artifact_bindings")).isZero();
        assertThat(count("agent_session_artifact_binding_origins")).isZero();
    }

    private static void insertSession(Connection connection, UUID session, String owner, Instant now)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO chat_sessions(session_id, user_name, created_at, updated_at)
                VALUES (?, ?, ?, ?)
                """)) {
            statement.setObject(1, session);
            statement.setString(2, owner);
            statement.setObject(3, now.atOffset(ZoneOffset.UTC));
            statement.setObject(4, now.atOffset(ZoneOffset.UTC));
            statement.executeUpdate();
        }
    }

    private static void insertFile(Connection connection, UUID id, String owner, String name, Instant now)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO file_metadata(
                    id, user_name, file_name, file_path, mime_type, file_size, created_at, updated_at
                ) VALUES (?, ?, ?, ?, 'text/plain', 12, ?, ?)
                """)) {
            statement.setObject(1, id);
            statement.setString(2, owner);
            statement.setString(3, name);
            statement.setString(4, "/legacy/" + name);
            statement.setObject(5, now.atOffset(ZoneOffset.UTC));
            statement.setObject(6, now.atOffset(ZoneOffset.UTC));
            statement.executeUpdate();
        }
    }

    private static void insertUserTurn(
            Connection connection,
            UUID turn,
            UUID session,
            Instant createdAt,
            String attachments
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO chat_messages(id, session_id, role, content, attachments, created_at)
                VALUES (?, ?, 'USER', 'question', CAST(? AS jsonb), ?)
                """)) {
            statement.setObject(1, turn);
            statement.setObject(2, session);
            statement.setString(3, attachments);
            statement.setObject(4, createdAt.atOffset(ZoneOffset.UTC));
            statement.executeUpdate();
        }
    }

    private int count(String table) throws SQLException {
        return Math.toIntExact(longValue("SELECT count(*) FROM " + table));
    }

    private long longValue(String sql) throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            result.next();
            return result.getLong(1);
        }
    }

    private UUID uuidValue(String sql) throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            result.next();
            return result.getObject(1, UUID.class);
        }
    }

    private static Connection connection() throws SQLException {
        return DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    private static void applyMigration(Connection connection, String path) throws SQLException {
        try (InputStream stream = LegacyAttachmentBindingReconcilerPostgresTest.class.getResourceAsStream(path)) {
            if (stream == null) {
                throw new IllegalStateException("Missing migration " + path);
            }
            execute(connection, new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException error) {
            throw new IllegalStateException(error);
        }
    }

    private static void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }
}
