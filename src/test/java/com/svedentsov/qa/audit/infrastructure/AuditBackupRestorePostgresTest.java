package com.svedentsov.qa.audit.infrastructure;

import com.svedentsov.qa.audit.application.AuditReconciliationReport;
import com.svedentsov.qa.audit.application.AuditReconciliationService;
import io.r2dbc.spi.ConnectionFactories;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.Container;
import org.testcontainers.containers.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Duration;

import static com.svedentsov.qa.audit.testing.AuditPostgresBaseline410Fixture.createSchedulerSourceTables;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * MIG-010 technical acceptance: a production-format pg_dump/pg_restore round trip preserves
 * canonical Audit rows plus their independently registered source expectations and leaves them
 * eligible for the normal reconciliation command.
 *
 * <p>This synthetic Testcontainers contract does not replace an operator-owned stage restore
 * drill, backup encryption/retention evidence, or a recovery-time measurement.</p>
 */
class AuditBackupRestorePostgresTest {

    private static final String SOURCE_DATABASE = "qa_agent_platform_audit_backup";
    private static final String RESTORED_DATABASE = "qa_agent_platform_audit_restored";
    private static final String DUMP_PATH = "/tmp/audit-events.dump";

    @Test
    void pgDumpRestorePreservesCanonicalEvidenceAndHealthyReconciliation() throws Exception {
        try (PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
                .withDatabaseName(SOURCE_DATABASE)
                .withUsername("qa")
                .withPassword("qa")) {
            postgres.start();
            prepareCluster(postgres);
            migrate(postgres, SOURCE_DATABASE);
            insertCanonicalEvent(postgres);
            try (Connection source = postgres.createConnection("");
                 Statement statement = source.createStatement()) {
                assertThat(scalar(statement, "SELECT count(*) FROM audit_events")).isOne();
                assertThat(scalar(statement, "SELECT count(*) FROM audit_source_expectations")).isOne();
            }

            Container.ExecResult dump = postgres.execInContainer(
                    "pg_dump", "--username", postgres.getUsername(),
                    "--dbname", SOURCE_DATABASE,
                    "--format", "custom", "--data-only", "--no-owner", "--no-privileges",
                    "--table", "public.audit_events",
                    "--table", "public.audit_source_expectations",
                    "--file", DUMP_PATH
            );
            assertThat(dump.getExitCode()).as(dump.getStderr()).isZero();

            createRestoredDatabase(postgres);
            migrate(postgres, RESTORED_DATABASE);
            Container.ExecResult restore = postgres.execInContainer(
                    "pg_restore", "--username", postgres.getUsername(),
                    "--dbname", RESTORED_DATABASE,
                    "--data-only", "--no-owner", "--no-privileges", "--exit-on-error",
                    DUMP_PATH
            );
            assertThat(restore.getExitCode()).as(restore.getStderr()).isZero();

            try (Connection restored = DriverManager.getConnection(
                    jdbcUrl(postgres, RESTORED_DATABASE), postgres.getUsername(), postgres.getPassword());
                 Statement statement = restored.createStatement()) {
                assertThat(scalar(statement, "SELECT count(*) FROM audit_events")).isOne();
                assertThat(scalar(statement, "SELECT count(*) FROM audit_source_expectations")).isOne();
                assertThat(scalar(statement, """
                        SELECT count(*)
                          FROM audit_events
                         WHERE event_id = '43000000-0000-4000-8000-000000000001'
                           AND source_system = 'schedule'
                           AND source_record_type = 'schedule_audit_events'
                           AND encode(digest(convert_to(canonical_payload, 'UTF8'), 'sha256'), 'hex')
                               = integrity_hash
                        """)).isOne();
                assertThat(scalar(statement, """
                        SELECT count(*)
                          FROM audit_source_expectations expectation
                          JOIN audit_events event
                            ON event.source_system = expectation.source_system
                           AND event.source_record_type = expectation.source_record_type
                           AND event.source_record_id = expectation.source_record_id
                           AND event.source_sequence = expectation.source_sequence
                         WHERE expectation.producer_id = 'schedule-projection'
                           AND expectation.expected_event_type = event.event_type
                           AND expectation.registered_at < now() - interval '2 minutes'
                        """)).isOne();
            }

            DatabaseClient restoredDatabase = DatabaseClient.create(ConnectionFactories.get(
                    r2dbcUrl(postgres, RESTORED_DATABASE)
            ));
            AuditReconciliationReport report = new AuditReconciliationService(restoredDatabase)
                    .reconcile()
                    .block(Duration.ofSeconds(30));
            assertThat(report).isNotNull();
            assertThat(report.healthy()).isTrue();
            assertThat(report.totalEvents()).isOne();
            assertThat(report.integrityMismatches()).isZero();
            assertThat(report.duplicateSourceIdentities()).isZero();
            assertThat(report.runtimeCompleteness().expectedEvents()).isOne();
            assertThat(report.runtimeCompleteness().actualEvents()).isOne();
            assertThat(report.runtimeCompleteness().breadthComplete()).isTrue();
        }
    }

    private static void prepareCluster(PostgreSQLContainer<?> postgres) throws Exception {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
            statement.execute("CREATE ROLE qa_audit_query NOLOGIN");
            statement.execute("CREATE ROLE qa_audit_retention NOLOGIN");
            statement.execute("CREATE ROLE qa_audit_retention_operator NOLOGIN");
            createAsyncTasks(statement);
        }
    }

    private static void createRestoredDatabase(PostgreSQLContainer<?> postgres) throws Exception {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE DATABASE " + RESTORED_DATABASE);
        }
        try (Connection connection = DriverManager.getConnection(
                jdbcUrl(postgres, RESTORED_DATABASE), postgres.getUsername(), postgres.getPassword());
             Statement statement = connection.createStatement()) {
            createAsyncTasks(statement);
        }
    }

    private static void createAsyncTasks(Statement statement) throws Exception {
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

    private static void migrate(PostgreSQLContainer<?> postgres, String database) {
        Flyway flyway = Flyway.configure()
                .dataSource(jdbcUrl(postgres, database), postgres.getUsername(), postgres.getPassword())
                .baselineVersion("410")
                .target("430")
                .load();
        flyway.baseline();
        flyway.migrate();
        flyway.validate();
    }

    private static void insertCanonicalEvent(PostgreSQLContainer<?> postgres) throws Exception {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            long scheduledJobId;
            try (ResultSet resultSet = statement.executeQuery("""
                    INSERT INTO scheduled_jobs (
                        name, trigger_type, handler_class, status, created_at
                    ) VALUES (
                        'backup-acceptance', 'MANUAL', 'BackupAcceptanceHandler', 'COMPLETED',
                        '2026-07-16T10:00:00Z'
                    ) RETURNING id
                    """)) {
                assertThat(resultSet.next()).isTrue();
                scheduledJobId = resultSet.getLong(1);
            }
            long sourceRecordId;
            try (ResultSet resultSet = statement.executeQuery("""
                    INSERT INTO schedule_audit_events (
                        scheduled_job_id, action, actor, source, created_at
                    ) VALUES (
                        %d, 'execute', 'backup-acceptance', 'scheduler',
                        '2026-07-16T10:00:00Z'
                    ) RETURNING id
                    """.formatted(scheduledJobId))) {
                assertThat(resultSet.next()).isTrue();
                sourceRecordId = resultSet.getLong(1);
            }
            statement.executeUpdate("""
                    INSERT INTO audit_events (
                        event_id, event_type, schema_version, category,
                        occurred_at, observed_at, recorded_at, environment,
                        action, outcome, severity, summary_code,
                        actor_type, actor_id, resource_scope_type,
                        source_system, source_record_type, source_record_id, source_sequence,
                        provenance, changes, metadata, data_classification, redaction_status,
                        retention_class, canonical_payload, integrity_hash
                    ) VALUES (
                        '43000000-0000-4000-8000-000000000001',
                        'system.scheduler.job_started', 1, 'SYSTEM_OPERATION',
                        '2026-07-16T10:00:00Z', '2026-07-16T10:00:00Z',
                        '2026-07-16T10:00:01Z', 'test',
                        'job_started', 'SUCCESS', 'INFO', 'audit.system.scheduler.job_started',
                        'SYSTEM', 'backup-test-scheduler', 'INSTANCE',
                        'schedule', 'schedule_audit_events', '%d', 0,
                        'NATIVE', '[]'::jsonb, '{}'::jsonb, 'INTERNAL', 'NOT_REQUIRED',
                        'SYSTEM_OPERATION', '{}',
                        encode(digest(convert_to('{}', 'UTF8'), 'sha256'), 'hex')
                    )
                    """.formatted(sourceRecordId));
            statement.execute("ALTER TABLE audit_source_expectations DISABLE TRIGGER "
                    + "trg_audit_source_expectations_append_only");
            try {
                statement.executeUpdate("""
                        UPDATE audit_source_expectations
                           SET registered_at = clock_timestamp() - interval '10 minutes'
                        """);
            } finally {
                statement.execute("ALTER TABLE audit_source_expectations ENABLE TRIGGER "
                        + "trg_audit_source_expectations_append_only");
            }
        }
    }

    private static long scalar(Statement statement, String sql) throws Exception {
        try (ResultSet resultSet = statement.executeQuery(sql)) {
            assertThat(resultSet.next()).isTrue();
            return resultSet.getLong(1);
        }
    }

    private static String jdbcUrl(PostgreSQLContainer<?> postgres, String database) {
        return "jdbc:postgresql://%s:%d/%s".formatted(
                postgres.getHost(), postgres.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT), database
        );
    }

    private static String r2dbcUrl(PostgreSQLContainer<?> postgres, String database) {
        return "r2dbc:postgresql://%s:%s@%s:%d/%s".formatted(
                postgres.getUsername(), postgres.getPassword(), postgres.getHost(),
                postgres.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT), database
        );
    }
}
