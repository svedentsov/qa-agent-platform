package com.svedentsov.qa.orchestration.runtime.source;

import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import io.r2dbc.postgresql.PostgresqlConnectionConfiguration;
import io.r2dbc.postgresql.PostgresqlConnectionFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import reactor.test.StepVerifier;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers(disabledWithoutDocker = true)
class SourceGrantServicePostgresTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(20);
    private static final UUID ACTOR_ID = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
    private static final UUID TARGET_ID = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    private static final UUID READER_ID = UUID.fromString("cccccccc-cccc-4ccc-8ccc-cccccccccccc");
    private static final String ACTOR = "owner@example.test";
    private static final String TARGET = "target@example.test";

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("source_grants")
            .withUsername("qa")
            .withPassword("qa");

    private static DatabaseClient database;
    private SourceGrantService service;
    private UUID pageId;
    private UUID fileId;
    private UUID sourceId;
    private UUID bindingId;

    @BeforeAll
    static void createSchema() throws SQLException {
        try (Connection connection = jdbcConnection()) {
            execute(connection, "CREATE EXTENSION IF NOT EXISTS pgcrypto");
            execute(connection, """
                    CREATE TABLE iam_users (
                        id UUID PRIMARY KEY,
                        username VARCHAR(100) NOT NULL,
                        normalized_username VARCHAR(100) NOT NULL UNIQUE,
                        display_name VARCHAR(200) NOT NULL,
                        status VARCHAR(16) NOT NULL
                    )
                    """);
            execute(connection, """
                    CREATE TABLE file_metadata (
                        id UUID PRIMARY KEY,
                        user_name VARCHAR(255) NOT NULL,
                        file_name VARCHAR(255) NOT NULL,
                        file_path VARCHAR(1024) NOT NULL,
                        mime_type VARCHAR(100) NOT NULL,
                        file_size BIGINT NOT NULL,
                        created_at TIMESTAMPTZ NOT NULL,
                        updated_at TIMESTAMPTZ NOT NULL
                    )
                    """);
            execute(connection, """
                    CREATE UNIQUE INDEX idx_file_metadata_user_name_file_name
                        ON file_metadata(user_name, file_name)
                    """);
            execute(connection, """
                    CREATE TABLE knowledge_pages (
                        id UUID PRIMARY KEY,
                        title VARCHAR(255) NOT NULL,
                        content TEXT NOT NULL,
                        created_by VARCHAR(255) NOT NULL,
                        source_file_id UUID REFERENCES file_metadata(id),
                        owner_user_id UUID REFERENCES iam_users(id),
                        created_at TIMESTAMPTZ NOT NULL,
                        updated_at TIMESTAMPTZ NOT NULL
                    )
                    """);
            execute(connection, """
                    CREATE TABLE agent_sources (
                        source_id UUID PRIMARY KEY,
                        owner_id VARCHAR(255) NOT NULL,
                        updated_at TIMESTAMPTZ NOT NULL,
                        deleted_at TIMESTAMPTZ
                    )
                    """);
            execute(connection, """
                    CREATE TABLE agent_source_legacy_origins (
                        origin_type VARCHAR(32) NOT NULL,
                        origin_id UUID NOT NULL,
                        source_id UUID NOT NULL REFERENCES agent_sources(source_id),
                        state VARCHAR(20) NOT NULL,
                        PRIMARY KEY(origin_type, origin_id)
                    )
                    """);
            execute(connection, """
                    CREATE TABLE agent_source_grants (
                        grant_id UUID PRIMARY KEY,
                        source_id UUID NOT NULL REFERENCES agent_sources(source_id),
                        grantee_user_id UUID NOT NULL REFERENCES iam_users(id),
                        permission VARCHAR(16) NOT NULL,
                        granted_by UUID NOT NULL REFERENCES iam_users(id),
                        created_at TIMESTAMPTZ NOT NULL,
                        revoked_at TIMESTAMPTZ,
                        revoked_by UUID REFERENCES iam_users(id)
                    )
                    """);
            execute(connection, """
                    CREATE TABLE vector_store (
                        id UUID PRIMARY KEY,
                        content TEXT,
                        metadata JSONB
                    )
                    """);
            execute(connection, """
                    CREATE TABLE agent_session_artifact_bindings (
                        binding_id UUID PRIMARY KEY,
                        source_id UUID NOT NULL,
                        owner_id VARCHAR(255) NOT NULL
                    )
                    """);
            applyMigration(connection, "/db/migration/V324__Protect_file_backed_knowledge_page_ownership.sql");
            applyMigration(connection, "/db/migration/V433__Add_atomic_knowledge_source_ownership_transfer.sql");
        }

        PostgresqlConnectionConfiguration configuration = PostgresqlConnectionConfiguration.builder()
                .host(postgres.getHost())
                .port(postgres.getFirstMappedPort())
                .database(postgres.getDatabaseName())
                .username(postgres.getUsername())
                .password(postgres.getPassword())
                .build();
        database = DatabaseClient.create(new PostgresqlConnectionFactory(configuration));
    }

    @BeforeEach
    void seedFixture() throws SQLException {
        database.sql("""
                        TRUNCATE agent_session_artifact_bindings,
                                 vector_store,
                                 agent_source_grants,
                                 agent_source_legacy_origins,
                                 knowledge_pages,
                                 agent_sources,
                                 file_metadata,
                                 iam_users
                        """)
                .then()
                .block(TIMEOUT);
        service = new SourceGrantService(database);
        pageId = UUID.randomUUID();
        fileId = UUID.randomUUID();
        sourceId = UUID.randomUUID();
        bindingId = UUID.randomUUID();

        try (Connection connection = jdbcConnection()) {
            execute(connection, """
                    INSERT INTO iam_users(id, username, normalized_username, display_name, status)
                    VALUES
                        ('%s', '%s', '%s', 'Owner', 'ACTIVE'),
                        ('%s', '%s', '%s', 'Target', 'ACTIVE'),
                        ('%s', 'reader@example.test', 'reader@example.test', 'Reader', 'ACTIVE')
                    """.formatted(ACTOR_ID, ACTOR, ACTOR, TARGET_ID, TARGET, TARGET, READER_ID));
            execute(connection, """
                    INSERT INTO file_metadata(
                        id, user_name, file_name, file_path, mime_type, file_size, created_at, updated_at
                    ) VALUES (
                        '%s', '%s', 'transfer-source.txt', 'artifact://transfer-source',
                        'text/plain', 42, now(), now()
                    )
                    """.formatted(fileId, ACTOR));
            execute(connection, """
                    INSERT INTO knowledge_pages(
                        id, title, content, created_by, source_file_id, owner_user_id, created_at, updated_at
                    ) VALUES (
                        '%s', 'Transfer source', 'SECRET', '%s', '%s', '%s', now(), now()
                    )
                    """.formatted(pageId, ACTOR, fileId, ACTOR_ID));
            execute(connection, """
                    INSERT INTO agent_sources(source_id, owner_id, updated_at)
                    VALUES ('%s', '%s', now())
                    """.formatted(sourceId, ACTOR));
            execute(connection, """
                    INSERT INTO agent_source_legacy_origins(origin_type, origin_id, source_id, state)
                    VALUES ('KNOWLEDGE_PAGE', '%s', '%s', 'RECONCILED')
                    """.formatted(pageId, sourceId));
            execute(connection, """
                    INSERT INTO agent_source_grants(
                        grant_id, source_id, grantee_user_id, permission, granted_by, created_at
                    ) VALUES
                        ('%s', '%s', '%s', 'READ', '%s', now()),
                        ('%s', '%s', '%s', 'READ', '%s', now())
                    """.formatted(
                    UUID.randomUUID(), sourceId, TARGET_ID, ACTOR_ID,
                    UUID.randomUUID(), sourceId, ACTOR_ID, TARGET_ID
            ));
            execute(connection, """
                    INSERT INTO vector_store(id, content, metadata)
                    VALUES (
                        '%s', 'SECRET',
                        jsonb_build_object(
                            'source_file_id', '%s',
                            'page_id', '%s',
                            'source_owner_id', '%s'
                        )
                    )
                    """.formatted(UUID.randomUUID(), fileId, pageId, ACTOR));
            execute(connection, """
                    INSERT INTO agent_session_artifact_bindings(binding_id, source_id, owner_id)
                    VALUES ('%s', '%s', '%s')
                    """.formatted(bindingId, sourceId, ACTOR));
        }
    }

    @Test
    void atomicallyTransfersEveryLiveAclProjectionButPreservesHistoricalBinding() throws SQLException {
        StepVerifier.create(service.transferKnowledgePageOwnership(
                        pageId,
                        ACTOR,
                        ACTOR_ID.toString(),
                        TARGET
                ))
                .assertNext(transfer -> {
                    assertThat(transfer.ownerUserId()).isEqualTo(TARGET_ID);
                    assertThat(transfer.username()).isEqualTo(TARGET);
                    assertThat(transfer.displayName()).isEqualTo("Target");
                    assertThat(transfer.transferredAt()).isNotNull();
                })
                .verifyComplete();

        assertThat(value("SELECT user_name FROM file_metadata WHERE id='" + fileId + "'"))
                .isEqualTo(TARGET);
        assertThat(value("SELECT owner_id FROM agent_sources WHERE source_id='" + sourceId + "'"))
                .isEqualTo(TARGET);
        assertThat(value("SELECT owner_user_id::text FROM knowledge_pages WHERE id='" + pageId + "'"))
                .isEqualTo(TARGET_ID.toString());
        assertThat(value("SELECT source_owner_id FROM knowledge_pages WHERE id='" + pageId + "'"))
                .isEqualTo(TARGET);
        assertThat(value("SELECT metadata->>'source_owner_id' FROM vector_store LIMIT 1"))
                .isEqualTo(TARGET);
        assertThat(value("SELECT count(*) FROM agent_source_grants WHERE revoked_at IS NULL"))
                .isEqualTo("0");
        assertThat(value("SELECT owner_id FROM agent_session_artifact_bindings WHERE binding_id='" + bindingId + "'"))
                .isEqualTo(ACTOR);

        StepVerifier.create(service.canManageKnowledgePage(pageId, ACTOR))
                .expectNext(false)
                .verifyComplete();
        StepVerifier.create(service.canManageKnowledgePage(pageId, TARGET))
                .expectNext(true)
                .verifyComplete();

        try (Connection connection = jdbcConnection()) {
            execute(connection, "UPDATE knowledge_pages SET source_owner_id='attacker' WHERE id='" + pageId + "'");
        }
        assertThat(value("SELECT source_owner_id FROM knowledge_pages WHERE id='" + pageId + "'"))
                .isEqualTo(TARGET);
    }

    @Test
    void failsClosedForNonOwnerWithoutResolvingTheTargetIntoAWrite() throws SQLException {
        StepVerifier.create(service.transferKnowledgePageOwnership(
                        pageId,
                        "reader@example.test",
                        READER_ID.toString(),
                        TARGET
                ))
                .expectError(ResourceNotFoundException.class)
                .verify();

        assertThat(value("SELECT owner_id FROM agent_sources WHERE source_id='" + sourceId + "'"))
                .isEqualTo(ACTOR);
        assertThat(value("SELECT user_name FROM file_metadata WHERE id='" + fileId + "'"))
                .isEqualTo(ACTOR);
    }

    @Test
    void fileNameConflictLeavesAllOwnershipRowsUntouched() throws SQLException {
        try (Connection connection = jdbcConnection()) {
            execute(connection, """
                    INSERT INTO file_metadata(
                        id, user_name, file_name, file_path, mime_type, file_size, created_at, updated_at
                    ) VALUES (
                        '%s', '%s', 'transfer-source.txt', 'artifact://existing-target-file',
                        'text/plain', 1, now(), now()
                    )
                    """.formatted(UUID.randomUUID(), TARGET));
        }

        StepVerifier.create(service.transferKnowledgePageOwnership(
                        pageId,
                        ACTOR,
                        ACTOR_ID.toString(),
                        TARGET
                ))
                .expectErrorMatches(error -> error instanceof IllegalArgumentException
                        && error.getMessage().contains("already has a file"))
                .verify();

        assertThat(value("SELECT owner_id FROM agent_sources WHERE source_id='" + sourceId + "'"))
                .isEqualTo(ACTOR);
        assertThat(value("SELECT source_owner_id FROM knowledge_pages WHERE id='" + pageId + "'"))
                .isEqualTo(ACTOR);
        assertThat(value("SELECT metadata->>'source_owner_id' FROM vector_store LIMIT 1"))
                .isEqualTo(ACTOR);
        assertThat(value("SELECT count(*) FROM agent_source_grants WHERE revoked_at IS NULL"))
                .isEqualTo("2");
    }

    private String value(String sql) throws SQLException {
        try (Connection connection = jdbcConnection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getString(1);
        }
    }

    private static void applyMigration(Connection connection, String path) throws SQLException {
        try (InputStream stream = SourceGrantServicePostgresTest.class.getResourceAsStream(path)) {
            if (stream == null) {
                throw new IllegalStateException("Missing migration " + path);
            }
            execute(connection, new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException error) {
            throw new IllegalStateException(error);
        }
    }

    private static Connection jdbcConnection() throws SQLException {
        return DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()
        );
    }

    private static void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }
}
