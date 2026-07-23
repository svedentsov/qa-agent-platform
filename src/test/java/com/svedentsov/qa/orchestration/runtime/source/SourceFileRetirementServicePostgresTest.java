package com.svedentsov.qa.orchestration.runtime.source;

import com.svedentsov.qa.shared.security.RequestIdentity;
import io.r2dbc.postgresql.PostgresqlConnectionConfiguration;
import io.r2dbc.postgresql.PostgresqlConnectionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.springframework.r2dbc.core.DatabaseClient;
import reactor.test.StepVerifier;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers(disabledWithoutDocker = true)
class SourceFileRetirementServicePostgresTest {

    private static final Instant NOW = Instant.parse("2026-07-20T10:30:00Z");

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform")
            .withUsername("qa")
            .withPassword("qa");

    private UUID fileId;
    private UUID pageId;
    private UUID sourceId;
    private UUID versionId;
    private SourceFileRetirementService service;

    @BeforeEach
    void setUp() throws SQLException {
        PostgresqlConnectionConfiguration configuration = PostgresqlConnectionConfiguration.builder()
                .host(postgres.getHost())
                .port(postgres.getFirstMappedPort())
                .database(postgres.getDatabaseName())
                .username(postgres.getUsername())
                .password(postgres.getPassword())
                .build();
        service = new SourceFileRetirementService(
                DatabaseClient.create(new PostgresqlConnectionFactory(configuration)),
                () -> NOW
        );

        try (Connection connection = jdbcConnection()) {
            execute(connection, "DROP TABLE IF EXISTS agent_source_legacy_origins");
            execute(connection, "DROP TABLE IF EXISTS agent_source_ingestion_outbox");
            execute(connection, "DROP TABLE IF EXISTS agent_source_versions");
            execute(connection, "DROP TABLE IF EXISTS agent_sources");
            execute(connection, """
                    CREATE TABLE agent_sources (
                        source_id UUID PRIMARY KEY,
                        owner_id VARCHAR(255) NOT NULL,
                        current_version_id UUID,
                        created_at TIMESTAMPTZ NOT NULL,
                        updated_at TIMESTAMPTZ NOT NULL,
                        deleted_at TIMESTAMPTZ
                    )
                    """);
            execute(connection, """
                    CREATE TABLE agent_source_versions (
                        version_id UUID PRIMARY KEY,
                        source_id UUID NOT NULL REFERENCES agent_sources(source_id),
                        status VARCHAR(32) NOT NULL,
                        failure_code VARCHAR(64),
                        failure_message TEXT,
                        created_at TIMESTAMPTZ NOT NULL,
                        updated_at TIMESTAMPTZ NOT NULL,
                        deleted_at TIMESTAMPTZ
                    )
                    """);
            execute(connection, """
                    CREATE TABLE agent_source_ingestion_outbox (
                        event_id UUID PRIMARY KEY,
                        source_id UUID NOT NULL REFERENCES agent_sources(source_id),
                        status VARCHAR(20) NOT NULL,
                        claimed_by VARCHAR(255),
                        claim_token UUID,
                        claimed_at TIMESTAMPTZ,
                        lease_expires_at TIMESTAMPTZ,
                        last_error_code VARCHAR(128),
                        last_error_message TEXT,
                        created_at TIMESTAMPTZ NOT NULL,
                        updated_at TIMESTAMPTZ NOT NULL,
                        completed_at TIMESTAMPTZ,
                        dead_lettered_at TIMESTAMPTZ,
                        optimistic_version BIGINT NOT NULL DEFAULT 0
                    )
                    """);
            execute(connection, """
                    CREATE TABLE agent_source_legacy_origins (
                        origin_type VARCHAR(32) NOT NULL,
                        origin_id UUID NOT NULL,
                        source_id UUID NOT NULL REFERENCES agent_sources(source_id),
                        PRIMARY KEY (origin_type, origin_id)
                    )
                    """);
        }

        fileId = UUID.randomUUID();
        pageId = UUID.randomUUID();
        sourceId = UUID.randomUUID();
        versionId = UUID.randomUUID();
        seed("alice");
    }

    @Test
    void retiresAllRegistryStateButPreservesOriginTombstone() throws SQLException {
        StepVerifier.create(service.retire(fileId, identity("alice")))
                .verifyComplete();

        assertThat(value("SELECT deleted_at IS NOT NULL FROM agent_sources WHERE source_id='" + sourceId + "'"))
                .isEqualTo("t");
        assertThat(value("SELECT status FROM agent_source_versions WHERE version_id='" + versionId + "'"))
                .isEqualTo("DELETED");
        assertThat(value("SELECT deleted_at IS NOT NULL FROM agent_source_versions WHERE version_id='" + versionId + "'"))
                .isEqualTo("t");
        assertThat(value("SELECT status FROM agent_source_ingestion_outbox WHERE source_id='" + sourceId + "'"))
                .isEqualTo("DEAD_LETTER");
        assertThat(value("SELECT last_error_code FROM agent_source_ingestion_outbox WHERE source_id='" + sourceId + "'"))
                .isEqualTo("SOURCE_GONE");
        assertThat(value("SELECT count(*) FROM agent_source_legacy_origins WHERE origin_id='" + fileId + "'"))
                .isEqualTo("1");

        StepVerifier.create(service.retire(fileId, identity("alice")))
                .verifyComplete();
    }

    @Test
    void failsClosedForNonOwnerWithoutRetiringSource() throws SQLException {
        StepVerifier.create(service.retire(fileId, identity("mallory")))
                .expectErrorMatches(error -> error instanceof SourceResolutionException failure
                        && failure.internalCode() == SourceFailureCode.SOURCE_FORBIDDEN
                        && sourceId.equals(failure.sourceId()))
                .verify();

        assertThat(value("SELECT deleted_at IS NULL FROM agent_sources WHERE source_id='" + sourceId + "'"))
                .isEqualTo("t");
        assertThat(value("SELECT status FROM agent_source_versions WHERE version_id='" + versionId + "'"))
                .isEqualTo("READY");
    }

    @Test
    void retiresStandaloneKnowledgePageButPreservesItsOriginTombstone() throws SQLException {
        StepVerifier.create(service.retireKnowledgePage(pageId, identity("alice")))
                .verifyComplete();

        assertThat(value("SELECT deleted_at IS NOT NULL FROM agent_sources WHERE source_id='" + sourceId + "'"))
                .isEqualTo("t");
        assertThat(value("SELECT status FROM agent_source_versions WHERE version_id='" + versionId + "'"))
                .isEqualTo("DELETED");
        assertThat(value("SELECT count(*) FROM agent_source_legacy_origins WHERE origin_type='KNOWLEDGE_PAGE'"
                + " AND origin_id='" + pageId + "'"))
                .isEqualTo("1");
    }

    private void seed(String owner) throws SQLException {
        try (Connection connection = jdbcConnection()) {
            execute(connection, """
                    INSERT INTO agent_sources(source_id, owner_id, created_at, updated_at)
                    VALUES ('%s', '%s', '2026-07-20T10:00:00Z', '2026-07-20T10:01:00Z')
                    """.formatted(sourceId, owner));
            execute(connection, """
                    INSERT INTO agent_source_versions(
                        version_id, source_id, status, created_at, updated_at
                    ) VALUES (
                        '%s', '%s', 'READY', '2026-07-20T10:00:00Z', '2026-07-20T10:02:00Z'
                    )
                    """.formatted(versionId, sourceId));
            execute(connection, "UPDATE agent_sources SET current_version_id='" + versionId
                    + "' WHERE source_id='" + sourceId + "'");
            execute(connection, """
                    INSERT INTO agent_source_legacy_origins(origin_type, origin_id, source_id)
                    VALUES ('FILE_METADATA', '%s', '%s')
                    """.formatted(fileId, sourceId));
            execute(connection, """
                    INSERT INTO agent_source_legacy_origins(origin_type, origin_id, source_id)
                    VALUES ('KNOWLEDGE_PAGE', '%s', '%s')
                    """.formatted(pageId, sourceId));
            execute(connection, """
                    INSERT INTO agent_source_ingestion_outbox(
                        event_id, source_id, status, created_at, updated_at
                    ) VALUES (
                        '%s', '%s', 'PENDING', '2026-07-20T10:02:00Z', '2026-07-20T10:02:00Z'
                    )
                    """.formatted(UUID.randomUUID(), sourceId));
        }
    }

    private RequestIdentity identity(String principal) {
        return RequestIdentity.authenticated(
                principal,
                principal,
                List.of(),
                List.of(),
                List.of(),
                List.of()
        );
    }

    private String value(String sql) throws SQLException {
        try (Connection connection = jdbcConnection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getString(1);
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
