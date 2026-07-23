package com.svedentsov.qa.audit.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.Container;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;

class AuditInvestigationProbePostgresTest {

    private static final String CONTAINER_SCRIPT = "/tmp/report-audit-investigations.sql";
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform_audit_investigation_probe")
            .withUsername("qa")
            .withPassword("qa")
            .withCopyFileToContainer(MountableFile.forHostPath(Path.of(
                    "scripts/postgres/maintenance/report-audit-investigations.sql"
            ).toAbsolutePath()), CONTAINER_SCRIPT);

    @BeforeAll
    static void setUp() throws Exception {
        POSTGRES.start();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("""
                    CREATE TABLE audit_events (
                        event_type TEXT NOT NULL,
                        category TEXT NOT NULL,
                        outcome TEXT NOT NULL,
                        actor_type TEXT,
                        actor_id TEXT,
                        initiator_type TEXT,
                        initiator_id TEXT,
                        target_type TEXT,
                        target_id TEXT,
                        correlation_id TEXT,
                        run_id UUID,
                        source_system TEXT NOT NULL,
                        recorded_at TIMESTAMPTZ NOT NULL
                    )
                    """);
            statement.executeUpdate("""
                    INSERT INTO audit_events (
                        event_type, category, outcome, actor_type, actor_id,
                        initiator_type, initiator_id, target_type, target_id,
                        correlation_id, run_id, source_system, recorded_at
                    ) VALUES
                    ('auth.login.succeeded', 'SECURITY_ACCESS', 'SUCCESS', 'HUMAN', 'actor-1',
                     'HUMAN', 'actor-1', 'USER', 'target-1', 'correlation-1', NULL,
                     'authentication', '2026-07-17T00:10:00Z'),
                    ('agent.run.completed', 'AGENT_LIFECYCLE', 'SUCCESS', 'AGENT', 'agent-1',
                     'HUMAN', 'initiator-1', 'AGENT_RUN', 'run-1', 'correlation-2',
                     '10000000-0000-0000-0000-000000000001', 'agent-runtime',
                     '2026-07-17T00:20:00Z'),
                    ('system.settings.updated', 'SYSTEM_OPERATION', 'SUCCESS', 'HUMAN', 'actor-2',
                     'HUMAN', 'actor-2', 'SYSTEM_SETTING', 'setting-1', 'correlation-3', NULL,
                     'system-settings', '2026-07-17T00:30:00Z')
                    """);
        }
    }

    @AfterAll
    static void tearDown() {
        POSTGRES.stop();
    }

    @Test
    void reviewedReadOnlyQueryReturnsAggregateOnlyProbeAndSurfacesStructuralDefects() throws Exception {
        JsonNode healthy = executeProbe();

        assertThat(healthy.path("evidenceType").asText())
                .isEqualTo("AUDIT_SCRIPTED_INVESTIGATION_RAW_PROBE");
        assertThat(healthy.path("containsIdentifiers").asBoolean()).isFalse();
        assertThat(healthy.path("iam").path("event_count").asLong()).isOne();
        assertThat(healthy.path("iam").path("missing_actor").asLong()).isZero();
        assertThat(healthy.path("iam").path("missing_target").asLong()).isZero();
        assertThat(healthy.path("iam").path("missing_correlation").asLong()).isZero();
        assertThat(healthy.path("iam").path("ambiguous_outcome").asLong()).isZero();
        assertThat(healthy.path("agent").path("event_count").asLong()).isOne();
        assertThat(healthy.path("agent").path("non_agent_executor").asLong()).isZero();
        assertThat(healthy.path("agent").path("missing_initiator").asLong()).isZero();
        assertThat(healthy.path("agent").path("missing_target").asLong()).isZero();
        assertThat(healthy.path("agent").path("missing_correlation").asLong()).isZero();
        assertThat(healthy.path("agent").path("missing_run").asLong()).isZero();
        assertThat(healthy.path("agent").path("ambiguous_terminal").asLong()).isZero();
        assertThat(healthy.path("system").path("event_count").asLong()).isOne();
        assertThat(healthy.path("system").path("unexpected_actor").asLong()).isZero();
        assertThat(healthy.path("system").path("missing_correlation").asLong()).isZero();
        assertThat(healthy.path("system").path("ambiguous_outcome").asLong()).isZero();
        assertThat(healthy.path("system").path("source_count").asLong()).isOne();
        assertThat(healthy.toString()).doesNotContain(
                "actor-1", "target-1", "correlation-1", "initiator-1", "run-1", "setting-1"
        );

        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    INSERT INTO audit_events (
                        event_type, category, outcome, actor_type, actor_id,
                        initiator_type, initiator_id, target_type, target_id,
                        correlation_id, run_id, source_system, recorded_at
                    ) VALUES (
                        'agent.run.failed', 'AGENT_LIFECYCLE', 'PARTIAL', 'HUMAN', 'bad-actor',
                        NULL, NULL, 'AGENT_RUN', NULL, NULL, NULL, 'agent-runtime',
                        '2026-07-17T00:40:00Z'
                    )
                    """);
        }

        JsonNode defective = executeProbe();
        assertThat(defective.path("agent").path("event_count").asLong()).isEqualTo(2L);
        assertThat(defective.path("agent").path("non_agent_executor").asLong()).isOne();
        assertThat(defective.path("agent").path("missing_initiator").asLong()).isOne();
        assertThat(defective.path("agent").path("missing_target").asLong()).isOne();
        assertThat(defective.path("agent").path("missing_correlation").asLong()).isOne();
        assertThat(defective.path("agent").path("missing_run").asLong()).isOne();
        assertThat(defective.path("agent").path("ambiguous_terminal").asLong()).isOne();
        assertThat(defective.toString()).doesNotContain("bad-actor");
    }

    private static JsonNode executeProbe() throws Exception {
        Container.ExecResult result = POSTGRES.execInContainer(
                "psql", "--no-psqlrc", "--quiet", "--tuples-only", "--no-align",
                "--username", POSTGRES.getUsername(), "--dbname", POSTGRES.getDatabaseName(),
                "--set", "from_utc=2026-07-17T00:00:00Z",
                "--set", "to_utc=2026-07-17T01:00:00Z",
                "--file", CONTAINER_SCRIPT
        );
        assertThat(result.getExitCode())
                .withFailMessage("psql failed: %s", result.getStderr())
                .isZero();
        assertThat(result.getStderr()).isBlank();
        return MAPPER.readTree(result.getStdout().trim());
    }
}
