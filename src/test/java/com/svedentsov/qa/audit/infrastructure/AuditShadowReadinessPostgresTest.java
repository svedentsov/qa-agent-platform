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

class AuditShadowReadinessPostgresTest {

    private static final String CONTAINER_SCRIPT = "/tmp/report-audit-shadow-readiness.sql";
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform_audit_shadow_readiness")
            .withUsername("qa")
            .withPassword("qa")
            .withCopyFileToContainer(MountableFile.forHostPath(Path.of(
                    "scripts/postgres/maintenance/report-audit-shadow-readiness.sql"
            ).toAbsolutePath()), CONTAINER_SCRIPT);

    @BeforeAll
    static void setUp() throws Exception {
        POSTGRES.start();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE EXTENSION pgcrypto");
            statement.execute("""
                    CREATE TABLE audit_source_expectations (
                        expected_event_type TEXT NOT NULL,
                        source_system TEXT NOT NULL,
                        source_record_type TEXT NOT NULL,
                        source_record_id TEXT NOT NULL,
                        source_sequence BIGINT NOT NULL,
                        registered_at TIMESTAMPTZ NOT NULL
                    )
                    """);
            statement.execute("""
                    CREATE TABLE audit_events (
                        event_id UUID PRIMARY KEY,
                        event_type TEXT NOT NULL,
                        source_system TEXT NOT NULL,
                        source_record_type TEXT NOT NULL,
                        source_record_id TEXT NOT NULL,
                        source_sequence BIGINT NOT NULL,
                        recorded_at TIMESTAMPTZ NOT NULL,
                        canonical_payload TEXT NOT NULL,
                        integrity_hash CHAR(64) NOT NULL
                    )
                    """);
            statement.executeUpdate("""
                    INSERT INTO audit_source_expectations (
                        expected_event_type, source_system, source_record_type,
                        source_record_id, source_sequence, registered_at
                    ) VALUES
                    ('access.user.created', 'iam', 'iam_security_audit_events',
                     'iam-record-1', 0, '2026-07-17T00:10:00Z'),
                    ('system.scheduler.job_started', 'schedule', 'schedule_audit_events',
                     'schedule-record-1', 0, '2026-07-17T00:20:00Z'),
                    ('system.scheduler.job_completed', 'schedule', 'schedule_audit_events',
                     'schedule-record-2', 0, '2026-07-17T00:30:00Z'),
                    ('system.scheduler.job_failed', 'schedule', 'schedule_audit_events',
                     'pending-record-1', 0, '2026-07-17T00:59:30Z')
                    """);
            statement.executeUpdate("""
                    INSERT INTO audit_events (
                        event_id, event_type, source_system, source_record_type,
                        source_record_id, source_sequence, recorded_at,
                        canonical_payload, integrity_hash
                    ) VALUES
                    ('10000000-0000-0000-0000-000000000001', 'access.user.created',
                     'iam', 'iam_security_audit_events', 'iam-record-1', 0,
                     '2026-07-17T00:10:01Z', '{}',
                     encode(digest(convert_to('{}', 'UTF8'), 'sha256'), 'hex')),
                    ('10000000-0000-0000-0000-000000000002', 'system.scheduler.job_started',
                     'schedule', 'schedule_audit_events', 'schedule-record-1', 0,
                     '2026-07-17T00:20:02Z', '{}',
                     encode(digest(convert_to('{}', 'UTF8'), 'sha256'), 'hex')),
                    ('10000000-0000-0000-0000-000000000003', 'system.scheduler.job_completed',
                     'schedule', 'schedule_audit_events', 'schedule-record-2', 0,
                     '2026-07-17T00:30:03Z', '{}',
                     encode(digest(convert_to('{}', 'UTF8'), 'sha256'), 'hex'))
                    """);
        }
    }

    @AfterAll
    static void tearDown() {
        POSTGRES.stop();
    }

    @Test
    void reviewedReadOnlyQueryReportsCoverageLagAndAggregateVolumeWithoutIdentifiers() throws Exception {
        JsonNode healthy = executeProbe();

        assertThat(healthy.path("evidenceType").asText())
                .isEqualTo("AUDIT_SHADOW_READINESS_RAW_PROBE");
        assertThat(healthy.path("containsIdentifiers").asBoolean()).isFalse();
        assertThat(healthy.path("graceSeconds").asLong()).isEqualTo(120L);
        assertThat(healthy.path("coverage").path("expected_events").asLong()).isEqualTo(3L);
        assertThat(healthy.path("coverage").path("actual_events").asLong()).isEqualTo(3L);
        assertThat(healthy.path("coverage").path("missing_events").asLong()).isZero();
        assertThat(healthy.path("coverage").path("duplicate_events").asLong()).isZero();
        assertThat(healthy.path("coverage").path("event_type_mismatches").asLong()).isZero();
        assertThat(healthy.path("coverage").path("integrity_mismatches").asLong()).isZero();
        assertThat(healthy.path("coverage").path("pending_expectations").asLong()).isOne();
        assertThat(healthy.path("coverage").path("coverage_ratio").asDouble()).isEqualTo(1.0);
        assertThat(healthy.path("coverage").path("p95_projection_lag_seconds").asDouble())
                .isGreaterThanOrEqualTo(2.0)
                .isLessThanOrEqualTo(3.0);
        assertThat(healthy.path("coverage").path("max_projection_lag_seconds").asDouble())
                .isEqualTo(3.0);
        assertThat(healthy.path("events").path("total_events").asLong()).isEqualTo(3L);
        assertThat(healthy.path("events").path("source_count").asLong()).isEqualTo(2L);
        assertThat(healthy.path("events").path("p95_stored_row_bytes").asDouble()).isPositive();
        assertThat(healthy.path("events").path("max_stored_row_bytes").asDouble())
                .isGreaterThanOrEqualTo(healthy.path("events").path("p95_stored_row_bytes").asDouble());
        assertThat(healthy.toString()).doesNotContain(
                "iam-record-1", "schedule-record-1", "schedule-record-2", "pending-record-1"
        );

        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    INSERT INTO audit_source_expectations (
                        expected_event_type, source_system, source_record_type,
                        source_record_id, source_sequence, registered_at
                    ) VALUES (
                        'audit.retention.completed', 'audit_retention', 'purge_run',
                        'missing-record-1', 0, '2026-07-17T00:40:00Z'
                    )
                    """);
        }

        JsonNode defective = executeProbe();
        assertThat(defective.path("coverage").path("expected_events").asLong()).isEqualTo(4L);
        assertThat(defective.path("coverage").path("actual_events").asLong()).isEqualTo(3L);
        assertThat(defective.path("coverage").path("missing_events").asLong()).isOne();
        assertThat(defective.path("coverage").path("coverage_ratio").asDouble()).isEqualTo(0.75);
        assertThat(defective.toString()).doesNotContain("missing-record-1");
    }

    private static JsonNode executeProbe() throws Exception {
        Container.ExecResult result = POSTGRES.execInContainer(
                "psql", "--no-psqlrc", "--quiet", "--tuples-only", "--no-align",
                "--username", POSTGRES.getUsername(), "--dbname", POSTGRES.getDatabaseName(),
                "--set", "from_utc=2026-07-17T00:00:00Z",
                "--set", "to_utc=2026-07-17T01:00:00Z",
                "--set", "grace_seconds=120",
                "--file", CONTAINER_SCRIPT
        );
        assertThat(result.getExitCode())
                .withFailMessage("psql failed: %s", result.getStderr())
                .isZero();
        assertThat(result.getStderr()).isBlank();
        return MAPPER.readTree(result.getStdout().trim());
    }
}
