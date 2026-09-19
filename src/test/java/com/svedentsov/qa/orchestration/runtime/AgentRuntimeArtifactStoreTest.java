package com.svedentsov.qa.orchestration.runtime;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.config.AgentArtifactStoreProperties;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.observability.OrchestrationTelemetry;
import io.r2dbc.postgresql.PostgresqlConnectionConfiguration;
import io.r2dbc.postgresql.PostgresqlConnectionFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** PostgreSQL-only contract for durable runtime artifacts and its least-privilege runtime role. */
@Testcontainers(disabledWithoutDocker = true)
class AgentRuntimeArtifactStoreTest {

    private static final String RUNTIME_ROLE = "qa_runtime";
    private static final String RUNTIME_PASSWORD = "runtime-artifact-test";
    private static final String INTERNAL_MARKER = "__INTERNAL_ARTIFACT_VERIFICATION__";
    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("agent_runtime_artifacts")
            .withUsername("qa")
            .withPassword("qa");

    private DatabaseClient databaseClient;
    private AgentRuntimeArtifactStore store;

    @BeforeAll
    static void createSchemaAndRuntimeRole() throws SQLException {
        try (Connection connection = ownerConnection(); Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE " + RUNTIME_ROLE
                    + " LOGIN PASSWORD '" + RUNTIME_PASSWORD + "' NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT");
        }
        applyMigration();
    }

    @BeforeEach
    void resetRows() throws SQLException {
        try (Connection connection = ownerConnection(); Statement statement = connection.createStatement()) {
            statement.execute("DELETE FROM agent_runtime_artifact_audits");
            statement.execute("DELETE FROM agent_runtime_artifacts");
        }

        PostgresqlConnectionFactory factory = runtimeFactory();
        databaseClient = DatabaseClient.create(factory);
        store = new AgentRuntimeArtifactStore(
                new AgentArtifactStoreProperties(30, "0 23 4 * * *", 30),
                databaseClient,
                new R2dbcTransactionManager(factory),
                new ObjectMapper().findAndRegisterModules(),
                Instant::now,
                new RandomIdSource(),
                OrchestrationTelemetry.noop()
        );
    }

    @Test
    void persistsAndResolvesPayloadThroughPostgresqlAcrossStoreInstances() {
        String content = "runtime-db-content-".repeat(320);
        String expectedHash = sha256(content);
        AgentRuntimeArtifact artifact = store.store(
                "capability-output",
                content,
                "preview",
                Map.of("tenantId", "tenant-a", "projectId", "project-a", "rawContentInTrace", false)
        );

        assertThat(artifact.artifactId()).startsWith("runtime-artifact-v2-");
        assertThat(artifact.contentHash()).isEqualTo(expectedHash);
        assertThat(artifact.originalLength()).isEqualTo(content.length());
        assertThat(artifact.metadata()).containsEntry("rawContentInTrace", false);
        assertThat(artifact.contentLocation()).startsWith("db://agent-runtime-artifacts/");

        AgentRuntimeArtifactStore restarted = store(Duration.ofDays(30));
        AgentRuntimeArtifactContent resolved = restarted.resolve(
                artifact.artifactId(), "tenant-a", "project-a", null);

        assertThat(resolved.status()).isEqualTo(AgentRuntimeArtifactResolutionStatus.RESOLVED);
        assertThat(resolved.content().length()).isEqualTo(content.length());
        assertThat(sha256(resolved.content())).isEqualTo(expectedHash);
        assertThat(resolved.artifact().contentHash()).isEqualTo(expectedHash);
    }

    @Test
    void enforcesScopeAndRejectsLegacyAndInternalClientReferences() {
        String content = "scoped-runtime-content-".repeat(12);
        AgentRuntimeArtifact artifact = store.store(
                "test-report", content, "preview", Map.of("tenantId", "tenant-a", "projectId", "project-a")
        );

        assertThat(store.resolve(artifact.artifactId(), "tenant-a", "project-b", null).status())
                .isEqualTo(AgentRuntimeArtifactResolutionStatus.ACCESS_DENIED);
        assertThat(store.resolve(artifact.artifactId(), "tenant-a", INTERNAL_MARKER, null).status())
                .isEqualTo(AgentRuntimeArtifactResolutionStatus.ACCESS_DENIED);
        assertThat(store.resolve("runtime-artifact-old-reference", null, null, null).status())
                .isEqualTo(AgentRuntimeArtifactResolutionStatus.UNRESOLVABLE_LEGACY_REFERENCE);
    }

    @Test
    void checksumMismatchFailsClosedWithoutReturningPayload() {
        String content = "checksum-runtime-content-".repeat(8);
        AgentRuntimeArtifact artifact = store.store("test-report", content, "preview", Map.of());
        executeOwner("UPDATE agent_runtime_artifacts SET content_hash = repeat('0', 64) "
                + "WHERE artifact_id = '" + artifact.artifactId() + "'");

        AgentRuntimeArtifactContent resolution = store.resolve(artifact.artifactId(), null, null, null);

        assertThat(resolution.status()).isEqualTo(AgentRuntimeArtifactResolutionStatus.CHECKSUM_MISMATCH);
        assertThat(resolution.content().isEmpty()).isTrue();
    }

    @Test
    void retentionDeletesExpiredRowAndAppendsMetadataOnlyAudit() throws SQLException {
        String content = "retention-runtime-content-".repeat(8);
        AgentRuntimeArtifact artifact = store(Duration.ofDays(1))
                .store("test-report", content, "preview", Map.of());

        assertThat(store.deleteExpired(Instant.now().plus(Duration.ofDays(2)), "retention-test"))
                .isEqualTo(1);
        assertThat(store.resolve(artifact.artifactId(), null, null, null).status())
                .isEqualTo(AgentRuntimeArtifactResolutionStatus.NOT_FOUND);
        assertThat(queryLong("SELECT COUNT(*) FROM agent_runtime_artifact_audits "
                + "WHERE artifact_id = '" + artifact.artifactId() + "' "
                + "AND action = 'DELETE_EXPIRED' AND status = 'EXPIRED'"))
                .isEqualTo(1L);
    }

    @Test
    void inventoryUsesBooleanAndHashesAndNeverSuggestsRegeneration() throws SQLException {
        String verifiedContent = "verified-runtime-content-".repeat(8);
        String corruptContent = "corrupt-runtime-content-".repeat(8);
        AgentRuntimeArtifact verified = store.store("test-report", verifiedContent, "preview", Map.of());
        AgentRuntimeArtifact corrupt = store.store("test-report", corruptContent, "preview", Map.of());
        executeOwner("UPDATE agent_runtime_artifacts SET content_hash = repeat('0', 64) "
                + "WHERE artifact_id = '" + corrupt.artifactId() + "'");

        List<AgentRuntimeArtifactIntegrityEntry> inventory = store.auditInventory("integrity-test");

        assertThat(inventory).anySatisfy(entry -> {
            assertThat(entry.artifactId()).isEqualTo(verified.artifactId());
            assertThat(entry.status()).isEqualTo(AgentRuntimeArtifactResolutionStatus.RESOLVED);
            assertThat(entry.excludedFromEvidence()).isFalse();
        }).anySatisfy(entry -> {
            assertThat(entry.artifactId()).isEqualTo(corrupt.artifactId());
            assertThat(entry.status()).isEqualTo(AgentRuntimeArtifactResolutionStatus.CHECKSUM_MISMATCH);
            assertThat(entry.excludedFromEvidence()).isTrue();
            assertThat(entry.remediation().toLowerCase()).doesNotContain("regenerate");
        });

        assertThat(queryLong("SELECT COUNT(*) FROM agent_runtime_artifact_audits "
                + "WHERE action = 'INTEGRITY_CLASSIFIED' AND remediation ILIKE '%regenerate%'"))
                .isZero();
        assertThat(queryLong("SELECT COUNT(*) FROM agent_runtime_artifact_audits "
                + "WHERE action = 'INTEGRITY_CLASSIFIED' AND remediation ILIKE '%' || ? || '%'",
                corruptContent
        )).isZero();
    }

    @Test
    void runtimeRoleHasOnlyStoreOperationsAndCanExecuteTheStore() throws SQLException {
        try (Connection connection = ownerConnection(); Statement statement = connection.createStatement()) {
            assertThat(booleanValue(statement, "SELECT has_table_privilege('" + RUNTIME_ROLE
                    + "', 'agent_runtime_artifacts', 'SELECT,INSERT,DELETE')")).isTrue();
            assertThat(booleanValue(statement, "SELECT NOT has_table_privilege('" + RUNTIME_ROLE
                    + "', 'agent_runtime_artifacts', 'UPDATE,TRUNCATE')")).isTrue();
            assertThat(booleanValue(statement, "SELECT has_table_privilege('" + RUNTIME_ROLE
                    + "', 'agent_runtime_artifact_audits', 'INSERT')")).isTrue();
            assertThat(booleanValue(statement, "SELECT NOT has_table_privilege('" + RUNTIME_ROLE
                    + "', 'agent_runtime_artifact_audits', 'SELECT,UPDATE,DELETE,TRUNCATE')")).isTrue();
            assertThat(booleanValue(statement, "SELECT has_sequence_privilege('" + RUNTIME_ROLE
                    + "', 'agent_runtime_artifact_audits_audit_id_seq', 'USAGE')")).isTrue();
            assertThat(booleanValue(statement, "SELECT NOT has_sequence_privilege('" + RUNTIME_ROLE
                    + "', 'agent_runtime_artifact_audits_audit_id_seq', 'SELECT,UPDATE')")).isTrue();
        }

        String content = "role-execution-content-".repeat(8);
        AgentRuntimeArtifact artifact = store.store("test-report", content, "preview", Map.of());
        assertThat(store.find(artifact.artifactId()).originalLength()).isEqualTo(content.length());
    }

    private AgentRuntimeArtifactStore store(Duration retention) {
        PostgresqlConnectionFactory factory = runtimeFactory();
        return new AgentRuntimeArtifactStore(
                new AgentArtifactStoreProperties(retention.toDays(), "0 23 4 * * *", 30),
                databaseClient,
                new R2dbcTransactionManager(factory),
                new ObjectMapper().findAndRegisterModules(),
                Instant::now,
                new RandomIdSource(),
                OrchestrationTelemetry.noop()
        );
    }

    private static PostgresqlConnectionFactory runtimeFactory() {
        return new PostgresqlConnectionFactory(PostgresqlConnectionConfiguration.builder()
                .host(postgres.getHost())
                .port(postgres.getFirstMappedPort())
                .database(postgres.getDatabaseName())
                .username(RUNTIME_ROLE)
                .password(RUNTIME_PASSWORD)
                .build());
    }

    private static Connection ownerConnection() throws SQLException {
        return DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    private static void applyMigration() {
        String path = "/db/migration/V869__Store_agent_runtime_artifacts_in_postgresql.sql";
        try (InputStream stream = AgentRuntimeArtifactStoreTest.class.getResourceAsStream(path)) {
            if (stream == null) {
                throw new IllegalStateException("Migration resource is missing: " + path);
            }
            try (Connection connection = ownerConnection(); Statement statement = connection.createStatement()) {
                statement.execute(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
            }
        } catch (IOException | SQLException error) {
            throw new IllegalStateException("V869 setup failed", error);
        }
    }

    private static void executeOwner(String sql) {
        try (Connection connection = ownerConnection(); Statement statement = connection.createStatement()) {
            statement.execute(sql);
        } catch (SQLException error) {
            throw new IllegalStateException("owner setup failed", error);
        }
    }

    private static long queryLong(String sql) throws SQLException {
        try (Connection connection = ownerConnection(); Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private static long queryLong(String sql, String parameter) throws SQLException {
        try (Connection connection = ownerConnection(); PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, parameter);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getLong(1);
            }
        }
    }

    private static boolean booleanValue(Statement statement, String sql) throws SQLException {
        try (ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getBoolean(1);
        }
    }

    private static String sha256(String value) {
        try {
            return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 unavailable", error);
        }
    }

    private static final class RandomIdSource implements OrchestrationIdSource {
        @Override
        public UUID next(String namespace) {
            return UUID.randomUUID();
        }
    }
}
