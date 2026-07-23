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

class AuditRollbackReplayEvidencePostgresTest {

    private static final String CONTAINER_SCRIPT = "/tmp/report-audit-rollback-replay.sql";
    private static final String TARGET_OUTBOX = "41000000-0000-4000-8000-000000000001";
    private static final String TARGET_EVENT = "42000000-0000-4000-8000-000000000001";
    private static final String OTHER_OUTBOX = "41000000-0000-4000-8000-000000000002";
    private static final String OTHER_EVENT = "42000000-0000-4000-8000-000000000002";
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform_audit_rollback_evidence")
            .withUsername("qa")
            .withPassword("qa")
            .withCopyFileToContainer(MountableFile.forHostPath(Path.of(
                    "scripts/postgres/maintenance/report-audit-rollback-replay.sql"
            ).toAbsolutePath()), CONTAINER_SCRIPT);

    @BeforeAll
    static void setUp() throws Exception {
        POSTGRES.start();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE EXTENSION pgcrypto");
            statement.execute("""
                    CREATE TABLE audit_events (
                        event_id UUID PRIMARY KEY,
                        event_type TEXT NOT NULL,
                        source_system TEXT NOT NULL,
                        source_record_type TEXT NOT NULL,
                        source_record_id TEXT NOT NULL,
                        source_sequence BIGINT NOT NULL,
                        canonical_payload TEXT NOT NULL,
                        integrity_hash CHAR(64) NOT NULL
                    )
                    """);
            statement.execute("""
                    CREATE TABLE audit_event_outbox (
                        outbox_id UUID PRIMARY KEY,
                        event_id UUID NOT NULL UNIQUE,
                        event_type TEXT NOT NULL,
                        status TEXT NOT NULL,
                        replay_count INTEGER NOT NULL DEFAULT 0,
                        last_replayed_at TIMESTAMPTZ,
                        last_replayed_by TEXT,
                        available_at TIMESTAMPTZ NOT NULL DEFAULT now(),
                        lease_until TIMESTAMPTZ
                    )
                    """);
            statement.executeUpdate("""
                    INSERT INTO audit_event_outbox (
                        outbox_id, event_id, event_type, status, available_at
                    ) VALUES
                    ('41000000-0000-4000-8000-000000000001',
                     '42000000-0000-4000-8000-000000000001',
                     'auth.login.failed', 'QUARANTINED', now()),
                    ('41000000-0000-4000-8000-000000000002',
                     '42000000-0000-4000-8000-000000000002',
                     'auth.login.succeeded', 'PUBLISHED', now())
                    """);
            statement.executeUpdate("""
                    INSERT INTO audit_events (
                        event_id, event_type, source_system, source_record_type,
                        source_record_id, source_sequence, canonical_payload, integrity_hash
                    ) VALUES (
                        '42000000-0000-4000-8000-000000000002',
                        'auth.login.succeeded', 'auth', 'login_attempt', 'other-source', 0,
                        '{}', encode(digest(convert_to('{}', 'UTF8'), 'sha256'), 'hex')
                    )
                    """);
        }
    }

    @AfterAll
    static void tearDown() {
        POSTGRES.stop();
    }

    @Test
    void reviewedProbeBindsExactReplayWithoutReturningRestrictedCoordinates() throws Exception {
        JsonNode before = executeProbe();
        assertThat(before.path("evidenceType").asText())
                .isEqualTo("AUDIT_ROLLBACK_REPLAY_RAW_PROBE");
        assertThat(before.path("containsIdentifiers").asBoolean()).isFalse();
        assertThat(before.path("target").path("rows").asLong()).isOne();
        assertThat(before.path("target").path("terminal_status").asText())
                .isEqualTo("QUARANTINED");
        assertThat(before.path("target").path("replay_count").asLong()).isZero();
        assertThat(before.path("target").path("canonical_rows").asLong()).isZero();
        assertThat(before.path("database").path("canonical_events").asLong()).isOne();
        assertThat(before.path("database").path("outbox_rows").asLong()).isEqualTo(2L);
        assertThat(before.path("database").path("quarantined_outbox").asLong()).isOne();

        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    UPDATE audit_event_outbox
                       SET status = 'PUBLISHED', replay_count = 1,
                           last_replayed_at = now(), last_replayed_by = 'stage-operator'
                     WHERE outbox_id = '41000000-0000-4000-8000-000000000001'
                    """);
            statement.executeUpdate("""
                    INSERT INTO audit_events (
                        event_id, event_type, source_system, source_record_type,
                        source_record_id, source_sequence, canonical_payload, integrity_hash
                    ) VALUES (
                        '42000000-0000-4000-8000-000000000001',
                        'auth.login.failed', 'auth', 'login_attempt', 'target-source', 0,
                        '{}', encode(digest(convert_to('{}', 'UTF8'), 'sha256'), 'hex')
                    )
                    """);
        }

        JsonNode after = executeProbe();
        assertThat(after.path("target").path("terminal_status").asText()).isEqualTo("PUBLISHED");
        assertThat(after.path("target").path("replay_count").asLong()).isOne();
        assertThat(after.path("target").path("canonical_rows").asLong()).isOne();
        assertThat(after.path("target").path("canonical_type_matches").asLong()).isOne();
        assertThat(after.path("target").path("replay_timestamp_recorded").asBoolean()).isTrue();
        assertThat(after.path("target").path("replay_operator_recorded").asBoolean()).isTrue();
        assertThat(after.path("database").path("canonical_events").asLong()).isEqualTo(2L);
        assertThat(after.path("database").path("outbox_rows").asLong()).isEqualTo(2L);
        assertThat(after.path("database").path("total_replay_count").asLong()).isOne();
        assertThat(after.path("database").path("published_outbox").asLong()).isEqualTo(2L);
        assertThat(after.path("database").path("quarantined_outbox").asLong()).isZero();
        assertThat(after.path("database").path("published_without_event").asLong()).isZero();
        assertThat(after.path("database").path("integrity_mismatches").asLong()).isZero();
        assertThat(after.toString()).doesNotContain(
                TARGET_OUTBOX, TARGET_EVENT, OTHER_OUTBOX, OTHER_EVENT,
                "target-source", "stage-operator"
        );

        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    UPDATE audit_events SET integrity_hash = repeat('0', 64)
                     WHERE event_id = '42000000-0000-4000-8000-000000000001'
                    """);
        }
        JsonNode defective = executeProbe();
        assertThat(defective.path("target").path("canonical_integrity_mismatches").asLong())
                .isOne();
        assertThat(defective.path("database").path("integrity_mismatches").asLong()).isOne();
        assertThat(defective.toString()).doesNotContain(TARGET_OUTBOX, TARGET_EVENT);
    }

    private static JsonNode executeProbe() throws Exception {
        Container.ExecResult result = POSTGRES.execInContainer(
                "psql", "--no-psqlrc", "--quiet", "--tuples-only", "--no-align",
                "--username", POSTGRES.getUsername(), "--dbname", POSTGRES.getDatabaseName(),
                "--set", "replay_outbox_id=" + TARGET_OUTBOX,
                "--file", CONTAINER_SCRIPT
        );
        assertThat(result.getExitCode())
                .withFailMessage("psql failed: %s", result.getStderr())
                .isZero();
        assertThat(result.getStderr()).isBlank();
        return MAPPER.readTree(result.getStdout().trim());
    }
}
