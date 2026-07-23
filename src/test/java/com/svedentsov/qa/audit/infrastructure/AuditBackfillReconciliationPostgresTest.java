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

class AuditBackfillReconciliationPostgresTest {

    private static final String CONTAINER_SCRIPT = "/tmp/report-audit-backfill-reconciliation.sql";
    private static final String FIRST_SOURCE = "20000000-0000-4000-8000-000000000001";
    private static final String SECOND_SOURCE = "20000000-0000-4000-8000-000000000002";
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform_audit_backfill_reconciliation")
            .withUsername("qa")
            .withPassword("qa")
            .withCopyFileToContainer(MountableFile.forHostPath(Path.of(
                    "scripts/postgres/maintenance/report-audit-backfill-reconciliation.sql"
            ).toAbsolutePath()), CONTAINER_SCRIPT);

    @BeforeAll
    static void setUp() throws Exception {
        POSTGRES.start();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE EXTENSION pgcrypto");
            statement.execute("""
                    CREATE TABLE iam_security_audit_events (
                        id UUID PRIMARY KEY,
                        occurred_at TIMESTAMPTZ NOT NULL
                    )
                    """);
            statement.execute("""
                    CREATE TABLE audit_events (
                        event_id UUID PRIMARY KEY,
                        source_system TEXT NOT NULL,
                        source_record_type TEXT NOT NULL,
                        source_record_id TEXT NOT NULL,
                        source_sequence BIGINT NOT NULL,
                        provenance TEXT NOT NULL,
                        canonical_payload TEXT NOT NULL,
                        integrity_hash CHAR(64) NOT NULL
                    )
                    """);
            statement.execute("""
                    CREATE TABLE audit_event_outbox (
                        event_id UUID NOT NULL,
                        status TEXT NOT NULL,
                        available_at TIMESTAMPTZ NOT NULL,
                        lease_until TIMESTAMPTZ
                    )
                    """);
            statement.execute("""
                    CREATE TABLE audit_retention_purge_runs (
                        run_id UUID PRIMARY KEY
                    )
                    """);
            statement.executeUpdate("""
                    INSERT INTO iam_security_audit_events (id, occurred_at) VALUES
                    ('20000000-0000-4000-8000-000000000001', '2026-07-17T09:00:00Z'),
                    ('20000000-0000-4000-8000-000000000002', '2026-07-17T09:01:00Z')
                    """);
            statement.executeUpdate("""
                    INSERT INTO audit_events (
                        event_id, source_system, source_record_type, source_record_id,
                        source_sequence, provenance, canonical_payload, integrity_hash
                    ) VALUES
                    ('30000000-0000-4000-8000-000000000001', 'iam',
                     'iam_security_audit_events', '20000000-0000-4000-8000-000000000001',
                     0, 'BACKFILLED_VERIFIED', '{}',
                     encode(digest(convert_to('{}', 'UTF8'), 'sha256'), 'hex')),
                    ('30000000-0000-4000-8000-000000000002', 'iam',
                     'iam_security_audit_events', '20000000-0000-4000-8000-000000000002',
                     0, 'NATIVE', '{}',
                     encode(digest(convert_to('{}', 'UTF8'), 'sha256'), 'hex'))
                    """);
        }
    }

    @AfterAll
    static void tearDown() {
        POSTGRES.stop();
    }

    @Test
    void reviewedReadOnlyProbeReconcilesExactSnapshotWithoutReturningCoordinates() throws Exception {
        JsonNode healthy = executeProbe();
        JsonNode counts = healthy.path("reconciliation");

        assertThat(healthy.path("evidenceType").asText())
                .isEqualTo("AUDIT_BACKFILL_RECONCILIATION_RAW_PROBE");
        assertThat(healthy.path("snapshotBounded").asBoolean()).isTrue();
        assertThat(healthy.path("containsIdentifiers").asBoolean()).isFalse();
        assertThat(counts.path("legacy_rows").asLong()).isEqualTo(2L);
        assertThat(counts.path("canonical_events").asLong()).isEqualTo(2L);
        assertThat(counts.path("canonical_source_rows").asLong()).isEqualTo(2L);
        assertThat(counts.path("source_rows_without_canonical").asLong()).isZero();
        assertThat(counts.path("backfilled_events").asLong()).isOne();
        assertThat(counts.path("native_events").asLong()).isOne();
        assertThat(counts.path("other_provenance_events").asLong()).isZero();
        assertThat(counts.path("duplicate_source_identities").asLong()).isZero();
        assertThat(counts.path("integrity_mismatches").asLong()).isZero();
        assertThat(counts.path("published_outbox_without_event").asLong()).isZero();
        assertThat(counts.path("claimable_outbox").asLong()).isZero();
        assertThat(counts.path("processing_outbox").asLong()).isZero();
        assertThat(counts.path("quarantined_outbox").asLong()).isZero();
        assertThat(counts.path("missing_retention_completion_events").asLong()).isZero();
        assertThat(counts.path("orphan_iam_events").asLong()).isZero();
        assertThat(healthy.toString()).doesNotContain(FIRST_SOURCE, SECOND_SOURCE);

        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    INSERT INTO audit_events (
                        event_id, source_system, source_record_type, source_record_id,
                        source_sequence, provenance, canonical_payload, integrity_hash
                    ) VALUES (
                        '30000000-0000-4000-8000-000000000003', 'iam',
                        'iam_security_audit_events', '20000000-0000-4000-8000-000000000001',
                        0, 'BACKFILLED_VERIFIED', '{}',
                        encode(digest(convert_to('{}', 'UTF8'), 'sha256'), 'hex')
                    )
                    """);
        }

        JsonNode defective = executeProbe();
        assertThat(defective.path("reconciliation").path("canonical_events").asLong())
                .isEqualTo(3L);
        assertThat(defective.path("reconciliation").path("duplicate_source_identities").asLong())
                .isOne();
        assertThat(defective.toString()).doesNotContain(FIRST_SOURCE, SECOND_SOURCE);
    }

    private static JsonNode executeProbe() throws Exception {
        Container.ExecResult result = POSTGRES.execInContainer(
                "psql", "--no-psqlrc", "--quiet", "--tuples-only", "--no-align",
                "--username", POSTGRES.getUsername(), "--dbname", POSTGRES.getDatabaseName(),
                "--set", "snapshot_upper_occurred_at=2026-07-17T09:01:00Z",
                "--set", "snapshot_upper_event_id=" + SECOND_SOURCE,
                "--file", CONTAINER_SCRIPT
        );
        assertThat(result.getExitCode())
                .withFailMessage("psql failed: %s", result.getStderr())
                .isZero();
        assertThat(result.getStderr()).isBlank();
        return MAPPER.readTree(result.getStdout().trim());
    }
}
