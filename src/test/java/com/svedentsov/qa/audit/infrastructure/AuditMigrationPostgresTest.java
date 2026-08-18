package com.svedentsov.qa.audit.infrastructure;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import static com.svedentsov.qa.audit.testing.AuditPostgresBaseline410Fixture.createSchedulerSourceTables;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuditMigrationPostgresTest {

    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform_audit")
            .withUsername("qa")
            .withPassword("qa");

    @BeforeAll
    static void migrate() throws SQLException {
        postgres.start();
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
            statement.execute("CREATE ROLE qa_audit_query NOLOGIN");
            statement.execute("CREATE ROLE qa_audit_retention NOLOGIN");
            statement.execute("CREATE ROLE qa_audit_retention_operator LOGIN PASSWORD 'retention-test'");
            statement.execute("""
                    CREATE TABLE async_tasks (
                        id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                        session_id UUID,
                        status VARCHAR(50) NOT NULL,
                        error_message TEXT,
                        created_at TIMESTAMPTZ NOT NULL,
                        updated_at TIMESTAMPTZ NOT NULL
                    )
                    """);
            createSchedulerSourceTables(statement);
        }
        Flyway flyway = Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .baselineVersion("410")
                .target("430")
                .load();
        flyway.baseline();
        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(20);
        flyway.validate();
        assertThat(flyway.migrate().migrationsExecuted).isZero();
    }

    @AfterAll
    static void stopPostgres() {
        postgres.stop();
    }

    @Test
    void migrationCreatesCanonicalSchemaAndForwardPermissions() throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(scalar(statement, "SELECT count(*) FROM iam_permissions")).isEqualTo(24L);
            assertThat(scalar(statement, """
                    SELECT count(*) FROM iam_permissions
                     WHERE code IN ('AUDIT_VIEW', 'AUDIT_VIEW_SENSITIVE', 'AUDIT_EXPORT', 'AUDIT_ADMIN')
                    """)).isEqualTo(4L);
            assertThat(scalar(statement, "SELECT count(*) FROM audit_events")).isZero();
            assertThat(scalar(statement, "SELECT count(*) FROM audit_event_outbox")).isZero();
            assertThat(scalar(statement, "SELECT count(*) FROM audit_retention_policies")).isEqualTo(5);
            assertThat(scalar(statement, "SELECT count(*) FROM audit_retention_policies WHERE enabled")).isZero();
            assertThat(scalar(statement, "SELECT count(*) FROM audit_source_expectations")).isZero();
        }
    }

    @Test
    void exportJobsPersistOnlyDigestsAndFreezeAuthorizationFilterAndSnapshot() throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    INSERT INTO audit_export_jobs (
                        job_id, requester_id, scope_snapshot, scope_hash,
                        filter_snapshot, filter_hash, snapshot_at, export_format, export_timezone,
                        status, download_token_hash, created_at, expires_at, updated_at
                    ) VALUES (
                        '81000000-0000-0000-0000-000000000001', 'admin-id',
                        '{"subjectId":"admin-id","mode":"INSTANCE_ADMIN","authoritySnapshot":["AUDIT_EXPORT"]}'::jsonb,
                        repeat('a', 64),
                        '{"from":"2026-07-15T00:00:00Z","to":"2026-07-16T00:00:00Z"}'::jsonb,
                        repeat('b', 64), now(), 'CSV', 'UTC', 'PENDING', repeat('c', 64),
                        now(), now() + interval '15 minutes', now()
                    )
                    """);

            assertThat(scalar(statement, """
                    SELECT count(*) FROM information_schema.columns
                     WHERE table_name = 'audit_export_jobs'
                       AND column_name IN ('download_token', 'artifact_secret', 'download_url')
                    """)).isZero();
            assertThat(scalar(statement, """
                    SELECT count(*) FROM information_schema.role_table_grants
                     WHERE table_name = 'audit_export_jobs' AND grantee = 'qa_runtime'
                       AND privilege_type IN ('SELECT', 'INSERT', 'UPDATE', 'DELETE')
                    """)).isEqualTo(4L);
            assertThat(scalar(statement, """
                    SELECT count(*) FROM information_schema.role_table_grants
                     WHERE table_name = 'audit_export_jobs'
                       AND grantee IN ('qa_audit_query', 'qa_audit_retention')
                    """)).isZero();

            assertThatThrownBy(() -> statement.executeUpdate("""
                    UPDATE audit_export_jobs
                       SET filter_snapshot = '{"from":"2020-01-01T00:00:00Z"}'::jsonb
                     WHERE job_id = '81000000-0000-0000-0000-000000000001'
                    """))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("immutable");

            assertThatThrownBy(() -> statement.executeUpdate("""
                    INSERT INTO audit_export_jobs (
                        job_id, requester_id, scope_snapshot, scope_hash,
                        filter_snapshot, filter_hash, snapshot_at, export_format, export_timezone,
                        status, download_token_hash, created_at, expires_at, updated_at
                    ) VALUES (
                        '81000000-0000-0000-0000-000000000002', 'admin-id', '{}'::jsonb, repeat('a', 64),
                        '{}'::jsonb, repeat('b', 64), now(), 'JSON', 'UTC', 'PENDING', 'raw-token',
                        now(), now() + interval '15 minutes', now()
                    )
                    """))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("ck_audit_export_token_hash");

            statement.executeUpdate("""
                    UPDATE audit_export_jobs
                       SET status = 'CANCELLED', artifact_cleanup_pending = TRUE
                     WHERE job_id = '81000000-0000-0000-0000-000000000001'
                    """);
            assertThat(scalar(statement, """
                    SELECT count(*) FROM audit_export_jobs
                     WHERE job_id = '81000000-0000-0000-0000-000000000001'
                       AND artifact_cleanup_pending
                    """)).isOne();
            assertThat(scalar(statement, """
                    WITH candidate AS (
                        SELECT job_id FROM audit_export_jobs
                         WHERE status IN ('FAILED', 'CANCELLED', 'EXPIRED', 'DOWNLOADED')
                           AND updated_at < now() + interval '1 day'
                           AND artifact_cleanup_pending = FALSE
                    ), deleted AS (
                        DELETE FROM audit_export_jobs job USING candidate
                         WHERE job.job_id = candidate.job_id
                        RETURNING 1
                    )
                    SELECT count(*) FROM deleted
                    """)).isZero();

            statement.executeUpdate("""
                    UPDATE audit_export_jobs
                       SET artifact_cleanup_pending = FALSE, artifact_cleaned_at = now()
                     WHERE job_id = '81000000-0000-0000-0000-000000000001'
                    """);
            assertThat(scalar(statement, """
                    WITH candidate AS (
                        SELECT job_id FROM audit_export_jobs
                         WHERE status IN ('FAILED', 'CANCELLED', 'EXPIRED', 'DOWNLOADED')
                           AND updated_at < now() + interval '1 day'
                           AND artifact_cleanup_pending = FALSE
                    ), deleted AS (
                        DELETE FROM audit_export_jobs job USING candidate
                         WHERE job.job_id = candidate.job_id
                        RETURNING 1
                    )
                    SELECT count(*) FROM deleted
                    """)).isOne();
        }
    }

    @Test
    void databaseEnforcesAppendOnlyPrivacyHashAndSourceIdentity() throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            insertEvent(statement, "40000000-0000-0000-0000-000000000001", "source-1", "now() - interval '2 days'");

            assertThatThrownBy(() -> statement.executeUpdate("""
                    UPDATE audit_events SET reason_code = 'tamper'
                     WHERE event_id = '40000000-0000-0000-0000-000000000001'
                    """))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("append-only");
            assertThatThrownBy(() -> statement.executeUpdate("""
                    DELETE FROM audit_events
                     WHERE event_id = '40000000-0000-0000-0000-000000000001'
                    """))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("approved retention manifest");
            assertThatThrownBy(() -> insertEvent(
                    statement, "40000000-0000-0000-0000-000000000002", "source-1", "now()"
            )).isInstanceOf(SQLException.class);
            assertThatThrownBy(() -> statement.executeUpdate(validInsert(
                    "40000000-0000-0000-0000-000000000003",
                    "source-3",
                    "now()",
                    "'{\"prompt\":\"secret\"}'::jsonb",
                    "encode(digest(convert_to('{}', 'UTF8'), 'sha256'), 'hex')"
            ))).isInstanceOf(SQLException.class);
            assertThatThrownBy(() -> statement.executeUpdate(validInsert(
                    "40000000-0000-0000-0000-000000000004",
                    "source-4",
                    "now()",
                    "'{}'::jsonb",
                    "repeat('0', 64)"
            ))).isInstanceOf(SQLException.class);
        }
    }

    @Test
    void runtimeQueryAndRetentionRolesHaveSeparatedCapabilities() throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("SET ROLE qa_runtime");
            try {
                insertEvent(statement, "40000000-0000-0000-0000-000000000010", "runtime-source", "now() - interval '2 days'");
                assertThat(scalar(statement, "SELECT count(*) FROM audit_events")).isPositive();
                assertThatThrownBy(() -> statement.executeUpdate("UPDATE audit_events SET reason_code = 'x'"))
                        .isInstanceOf(SQLException.class);
                assertThatThrownBy(() -> statement.executeUpdate("DELETE FROM audit_events"))
                        .isInstanceOf(SQLException.class);
                assertThatThrownBy(() -> statement.execute("TRUNCATE audit_events"))
                        .isInstanceOf(SQLException.class);
                statement.executeUpdate("""
                        INSERT INTO audit_event_outbox (event_id, event_type, payload_json)
                        VALUES (
                            '40000000-0000-0000-0000-000000000011',
                            'system.scheduler.job_started',
                            '{"eventId":"40000000-0000-0000-0000-000000000011"}'::jsonb
                        )
                        """);
                assertThatThrownBy(() -> statement.executeUpdate("DELETE FROM audit_event_outbox"))
                        .isInstanceOf(SQLException.class);
                assertThatThrownBy(() -> statement.executeUpdate("""
                        INSERT INTO audit_retention_policies (
                            retention_class, retain_for, enabled, updated_by
                        ) VALUES ('SYSTEM_OPERATION', interval '1 day', true, 'runtime')
                        """))
                        .isInstanceOf(SQLException.class);
            } finally {
                statement.execute("RESET ROLE");
            }

            statement.execute("SET ROLE qa_audit_query");
            try {
                assertThat(scalar(statement, "SELECT count(*) FROM audit_events")).isPositive();
                assertThatThrownBy(() -> insertEvent(
                        statement, "40000000-0000-0000-0000-000000000012", "query-source", "now()"
                )).isInstanceOf(SQLException.class);
                assertThatThrownBy(() -> statement.executeQuery("SELECT * FROM audit_event_outbox"))
                        .isInstanceOf(SQLException.class);
            } finally {
                statement.execute("RESET ROLE");
            }

            statement.execute("""
                    UPDATE audit_retention_policies
                       SET retain_for = interval '1 day',
                           enabled = true,
                           updated_by = 'integration-test'
                     WHERE retention_class = 'SYSTEM_OPERATION'
                    """);
            insertEvent(
                    statement,
                    "40000000-0000-0000-0000-000000000013",
                    "retention-recent-source",
                    "now()"
            );
            statement.execute("SET ROLE qa_audit_retention");
            try {
                assertThatThrownBy(() -> statement.executeUpdate("""
                        DELETE FROM audit_events
                         WHERE event_id = '40000000-0000-0000-0000-000000000013'
                        """))
                        .isInstanceOf(SQLException.class);
                assertThatThrownBy(() -> statement.executeUpdate("""
                        DELETE FROM audit_events
                         WHERE event_id = '40000000-0000-0000-0000-000000000010'
                        """))
                        .isInstanceOf(SQLException.class);
                assertThatThrownBy(() -> statement.executeUpdate("UPDATE audit_events SET reason_code = 'x'"))
                        .isInstanceOf(SQLException.class);
            } finally {
                statement.execute("RESET ROLE");
            }
            assertThat(scalar(statement, """
                    SELECT count(*) FROM audit_events
                     WHERE event_id = '40000000-0000-0000-0000-000000000010'
                    """)).isOne();
        }
    }

    private static void insertEvent(
            Statement statement,
            String eventId,
            String sourceRecordId,
            String recordedAtExpression
    ) throws SQLException {
        statement.executeUpdate(validInsert(
                eventId,
                sourceRecordId,
                recordedAtExpression,
                "'{}'::jsonb",
                "encode(digest(convert_to('{}', 'UTF8'), 'sha256'), 'hex')"
        ));
    }

    private static String validInsert(
            String eventId,
            String sourceRecordId,
            String recordedAtExpression,
            String metadataExpression,
            String hashExpression
    ) {
        return """
                INSERT INTO audit_events (
                    event_id, event_type, schema_version, category,
                    occurred_at, observed_at, recorded_at, environment,
                    action, outcome, severity, summary_code,
                    actor_type, actor_id,
                    resource_scope_type,
                    source_system, source_record_type, source_record_id, source_sequence, provenance,
                    changes, metadata, data_classification, redaction_status, retention_class,
                    canonical_payload, integrity_hash
                ) VALUES (
                    '%s', 'system.scheduler.job_started', 1, 'SYSTEM_OPERATION',
                    now(), now(), %s, 'test',
                    'job_started', 'SUCCESS', 'INFO', 'audit.system.scheduler.job_started',
                    'SYSTEM', 'scheduler',
                    'INSTANCE',
                    'schedule', 'scheduled_job', '%s', 0, 'NATIVE',
                    '[]'::jsonb, %s, 'INTERNAL', 'NOT_REQUIRED', 'SYSTEM_OPERATION',
                    '{}', %s
                )
                """.formatted(eventId, recordedAtExpression, sourceRecordId, metadataExpression, hashExpression);
    }

    private static long scalar(Statement statement, String sql) throws SQLException {
        try (ResultSet resultSet = statement.executeQuery(sql)) {
            assertThat(resultSet.next()).isTrue();
            return resultSet.getLong(1);
        }
    }
}
