package com.svedentsov.qa.audit.infrastructure;

import com.svedentsov.qa.audit.application.AuditRuntimeCompletenessSnapshot;
import com.svedentsov.qa.audit.application.AuditRuntimeProducerCompleteness;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactoryOptions;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;

import static com.svedentsov.qa.audit.testing.AuditPostgresBaseline410Fixture.createSchedulerSourceTables;
import static io.r2dbc.spi.ConnectionFactoryOptions.PASSWORD;
import static io.r2dbc.spi.ConnectionFactoryOptions.USER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuditExportRuntimeCompletenessPostgresTest {

    private static final String ROLLED_BACK = "95000000-0000-0000-0000-000000000001";
    private static final String ACTUAL = "95000000-0000-0000-0000-000000000002";
    private static final String MISSING = "95000000-0000-0000-0000-000000000003";
    private static final String COMPLETED = "95000000-0000-0000-0000-000000000004";
    private static final String FAILED = "95000000-0000-0000-0000-000000000005";
    private static final String WRONG = "95000000-0000-0000-0000-000000000006";
    private static final String CANCELLED = "95000000-0000-0000-0000-000000000007";
    private static final String EXPIRED = "95000000-0000-0000-0000-000000000008";

    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform_audit_export_runtime")
            .withUsername("qa")
            .withPassword("qa");

    @BeforeAll
    static void migrate() throws SQLException {
        POSTGRES.start();
        try (Connection connection = POSTGRES.createConnection("");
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
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .baselineVersion("410")
                .target("430")
                .load();
        flyway.baseline();
        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(20);
        flyway.validate();
    }

    @AfterAll
    static void stopPostgres() {
        POSTGRES.stop();
    }

    @Test
    void exportJobStateMachineRegistersIndependentExactAndImmutableExpectations() throws Exception {
        assertRollbackLeavesNeitherSourceNorExpectation();

        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            insertJob(statement, ACTUAL);
            insertJob(statement, MISSING);
            assertRequestedCoordinates(statement, ACTUAL);
            assertRequestedCoordinates(statement, MISSING);
            insertCanonicalRequested(statement, ACTUAL);
            ageExpectations(statement, ACTUAL, MISSING);
        }

        Instant observedAt = Instant.now();
        AuditRuntimeCompletenessSnapshot snapshot = new AuditRuntimeCompletenessRepository(client())
                .snapshot(
                        observedAt.minus(Duration.ofHours(1)),
                        observedAt.minus(Duration.ofMinutes(2)),
                        observedAt
                )
                .block(Duration.ofSeconds(20));

        assertThat(snapshot).isNotNull();
        assertThat(snapshot.instrumentedEventTypes()).isEqualTo(58);
        assertThat(snapshot.catalogEventTypes()).isEqualTo(58);
        assertThat(snapshot.breadthComplete()).isTrue();
        AuditRuntimeProducerCompleteness export = snapshot.producers().get("audit-export-service");
        assertThat(export).isNotNull();
        assertThat(export.expectedEvents()).isEqualTo(2L);
        assertThat(export.actualEvents()).isOne();
        assertThat(export.missingEvents()).isOne();

        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            assertCompletedFailedAndDownloadedTransitions(statement);
            assertWrongAndNonAuditedTransitionsDoNotRegisterRows(statement);
            assertLedgerRoleImmutability(statement);
        }
    }

    private static void assertRollbackLeavesNeitherSourceNorExpectation() throws SQLException {
        try (Connection connection = POSTGRES.createConnection("")) {
            connection.setAutoCommit(false);
            try (Statement statement = connection.createStatement()) {
                insertJob(statement, ROLLED_BACK);
                assertThat(expectationCount(statement, ROLLED_BACK)).isOne();
                connection.rollback();
            }
        }
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(scalar(statement, "SELECT count(*) FROM audit_export_jobs WHERE job_id = '"
                    + ROLLED_BACK + "'"))
                    .isZero();
            assertThat(expectationCount(statement, ROLLED_BACK)).isZero();
        }
    }

    private static void assertCompletedFailedAndDownloadedTransitions(Statement statement) throws SQLException {
        insertJob(statement, COMPLETED);
        transitionToProcessing(statement, COMPLETED);
        assertThat(expectationCount(statement, COMPLETED)).isOne();
        transitionToCompleted(statement, COMPLETED);

        assertThat(scalar(statement, expectationSql(COMPLETED, 1, "audit.export.completed"))).isOne();
        assertThat(scalar(statement, expectationSql(COMPLETED, 1, "audit.export.failed"))).isZero();
        assertThat(scalar(statement, """
                SELECT count(*)
                  FROM audit_source_expectations expectation
                  JOIN audit_export_jobs job ON job.job_id::TEXT = expectation.source_record_id
                 WHERE job.job_id = '%s'
                   AND expectation.source_sequence = 1
                   AND expectation.expected_at = job.completed_at
                """.formatted(COMPLETED))).isOne();

        assertThatThrownBy(() -> statement.executeUpdate("""
                UPDATE audit_export_jobs
                   SET status = 'FAILED', failure_code = 'WRONG_TERMINAL',
                       artifact_cleanup_pending = TRUE, updated_at = now()
                 WHERE job_id = '%s'
                """.formatted(COMPLETED)))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("Invalid Audit export status transition");
        assertThat(scalar(statement, expectationSql(COMPLETED, 1, "audit.export.failed"))).isZero();

        statement.executeUpdate("""
                UPDATE audit_export_jobs
                   SET status = 'DOWNLOADED', download_count = 1,
                       artifact_cleanup_pending = TRUE, updated_at = now()
                 WHERE job_id = '%s'
                """.formatted(COMPLETED));
        assertThat(scalar(statement, expectationSql(COMPLETED, 2, "audit.export.downloaded"))).isOne();
        assertThat(scalar(statement, """
                SELECT count(*)
                  FROM audit_source_expectations expectation
                  JOIN audit_export_jobs job ON job.job_id::TEXT = expectation.source_record_id
                 WHERE job.job_id = '%s'
                   AND expectation.source_sequence = 2
                   AND expectation.expected_at = job.updated_at
                """.formatted(COMPLETED))).isOne();

        long beforeCleanup = expectationCount(statement, COMPLETED);
        statement.executeUpdate("""
                UPDATE audit_export_jobs
                   SET artifact_cleanup_pending = FALSE, artifact_cleaned_at = now()
                 WHERE job_id = '%s'
                """.formatted(COMPLETED));
        assertThat(expectationCount(statement, COMPLETED)).isEqualTo(beforeCleanup);

        insertJob(statement, FAILED);
        transitionToProcessing(statement, FAILED);
        statement.executeUpdate("""
                UPDATE audit_export_jobs
                   SET status = 'FAILED', failure_code = 'ARTIFACT_GENERATION_FAILED',
                       lease_owner = NULL, lease_until = NULL,
                       artifact_cleanup_pending = TRUE, updated_at = now()
                 WHERE job_id = '%s'
                """.formatted(FAILED));
        assertThat(scalar(statement, expectationSql(FAILED, 1, "audit.export.failed"))).isOne();
        assertThat(scalar(statement, expectationSql(FAILED, 1, "audit.export.completed"))).isZero();
        assertThat(scalar(statement, """
                SELECT count(*)
                  FROM audit_source_expectations expectation
                  JOIN audit_export_jobs job ON job.job_id::TEXT = expectation.source_record_id
                 WHERE job.job_id = '%s'
                   AND expectation.source_sequence = 1
                   AND expectation.expected_at = job.updated_at
                """.formatted(FAILED))).isOne();
    }

    private static void assertWrongAndNonAuditedTransitionsDoNotRegisterRows(Statement statement)
            throws SQLException {
        insertJob(statement, WRONG);
        assertThatThrownBy(() -> transitionToCompleted(statement, WRONG))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("Invalid Audit export status transition");
        assertThat(expectationCount(statement, WRONG)).isOne();
        assertThat(scalar(statement, """
                SELECT count(*) FROM audit_source_expectations
                 WHERE source_record_id = '%s' AND source_sequence > 0
                """.formatted(WRONG))).isZero();

        insertJob(statement, CANCELLED);
        statement.executeUpdate("""
                UPDATE audit_export_jobs
                   SET status = 'CANCELLED', artifact_cleanup_pending = TRUE, updated_at = now()
                 WHERE job_id = '%s'
                """.formatted(CANCELLED));
        assertThat(expectationCount(statement, CANCELLED)).isOne();

        insertJob(statement, EXPIRED);
        statement.executeUpdate("""
                UPDATE audit_export_jobs
                   SET status = 'EXPIRED', artifact_cleanup_pending = TRUE, updated_at = now()
                 WHERE job_id = '%s'
                """.formatted(EXPIRED));
        assertThat(expectationCount(statement, EXPIRED)).isOne();
    }

    private static void assertLedgerRoleImmutability(Statement statement) throws SQLException {
        assertThatThrownBy(() -> statement.executeUpdate("""
                UPDATE audit_source_expectations SET expected_at = expected_at
                 WHERE producer_id = 'audit-export-service'
                """))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("append-only");

        for (String role : new String[]{"qa_runtime", "qa_audit_query"}) {
            statement.execute("SET ROLE " + role);
            try {
                assertThat(scalar(statement, """
                        SELECT count(*) FROM audit_source_expectations
                         WHERE producer_id = 'audit-export-service'
                        """)).isPositive();
                assertThatThrownBy(() -> statement.executeUpdate("""
                        UPDATE audit_source_expectations SET expected_at = expected_at
                         WHERE producer_id = 'audit-export-service'
                        """)).isInstanceOf(SQLException.class);
                assertThatThrownBy(() -> statement.executeUpdate("""
                        DELETE FROM audit_source_expectations
                         WHERE producer_id = 'audit-export-service'
                        """)).isInstanceOf(SQLException.class);
            } finally {
                statement.execute("RESET ROLE");
            }
        }

        statement.execute("SET ROLE qa_audit_retention");
        try {
            assertThatThrownBy(() -> statement.executeQuery("SELECT * FROM audit_source_expectations"))
                    .isInstanceOf(SQLException.class);
        } finally {
            statement.execute("RESET ROLE");
        }
    }

    private static void insertJob(Statement statement, String jobId) throws SQLException {
        statement.executeUpdate("""
                INSERT INTO audit_export_jobs (
                    job_id, requester_id, scope_snapshot, scope_hash,
                    filter_snapshot, filter_hash, snapshot_at,
                    export_format, export_timezone, status,
                    download_token_hash, created_at, expires_at, updated_at
                ) VALUES (
                    '%s', 'runtime-export-user', '{}'::jsonb, repeat('a', 64),
                    '{}'::jsonb, repeat('b', 64), now() - interval '10 minutes',
                    'CSV', 'UTC', 'PENDING', repeat('c', 64),
                    now() - interval '10 minutes', now() + interval '1 hour',
                    now() - interval '10 minutes'
                )
                """.formatted(jobId));
    }

    private static void transitionToProcessing(Statement statement, String jobId) throws SQLException {
        statement.executeUpdate("""
                UPDATE audit_export_jobs
                   SET status = 'PROCESSING', lease_owner = 'runtime-export-worker',
                       lease_until = now() + interval '5 minutes',
                       started_at = now(), updated_at = now()
                 WHERE job_id = '%s'
                """.formatted(jobId));
    }

    private static void transitionToCompleted(Statement statement, String jobId) throws SQLException {
        statement.executeUpdate("""
                UPDATE audit_export_jobs
                   SET status = 'COMPLETED', row_count = 1, byte_count = 10,
                       artifact_ref = '%s.audx', artifact_digest = repeat('d', 64),
                       completed_at = now(), updated_at = now(),
                       lease_owner = NULL, lease_until = NULL
                 WHERE job_id = '%s'
                """.formatted(jobId, jobId));
    }

    private static void assertRequestedCoordinates(Statement statement, String jobId) throws SQLException {
        assertThat(scalar(statement, """
                SELECT count(*)
                  FROM audit_source_expectations expectation
                  JOIN audit_export_jobs job ON job.job_id::TEXT = expectation.source_record_id
                 WHERE job.job_id = '%s'
                   AND expectation.producer_id = 'audit-export-service'
                   AND expectation.expected_event_type = 'audit.export.requested'
                   AND expectation.source_system = 'audit-export'
                   AND expectation.source_record_type = 'export_job'
                   AND expectation.source_sequence = 0
                   AND expectation.expected_at = job.created_at
                   AND expectation.registered_at > job.created_at
                """.formatted(jobId))).isOne();
    }

    private static void ageExpectations(Statement statement, String... jobIds) throws SQLException {
        statement.execute("ALTER TABLE audit_source_expectations DISABLE TRIGGER "
                + "trg_audit_source_expectations_append_only");
        try {
            statement.executeUpdate("""
                    UPDATE audit_source_expectations
                       SET registered_at = clock_timestamp() - interval '10 minutes'
                     WHERE source_system = 'audit-export'
                       AND source_record_id IN ('%s')
                    """.formatted(String.join("','", jobIds)));
        } finally {
            statement.execute("ALTER TABLE audit_source_expectations ENABLE TRIGGER "
                    + "trg_audit_source_expectations_append_only");
        }
    }

    private static void insertCanonicalRequested(Statement statement, String jobId) throws SQLException {
        statement.executeUpdate("""
                INSERT INTO audit_events (
                    event_id, event_type, schema_version, category,
                    occurred_at, observed_at, recorded_at, environment,
                    action, outcome, severity, summary_code,
                    actor_type, actor_id, resource_scope_type,
                    source_system, source_record_type, source_record_id, source_sequence, provenance,
                    changes, metadata, data_classification, redaction_status, retention_class,
                    canonical_payload, integrity_hash
                ) VALUES (
                    '96000000-0000-0000-0000-000000000001', 'audit.export.requested', 1,
                    'CONTROL_PLANE', now(), now(), now(), 'test',
                    'runtime_export_fixture', 'SUCCESS', 'INFO', 'audit.export.requested',
                    'SYSTEM', 'runtime-export-fixture', 'INSTANCE',
                    'audit-export', 'export_job', '%s', 0, 'NATIVE',
                    '[]'::jsonb, '{}'::jsonb, 'INTERNAL', 'NOT_REQUIRED', 'SYSTEM_OPERATION',
                    '{}', encode(digest(convert_to('{}', 'UTF8'), 'sha256'), 'hex')
                )
                """.formatted(jobId));
    }

    private static String expectationSql(String jobId, long sequence, String eventType) {
        return """
                SELECT count(*) FROM audit_source_expectations
                 WHERE producer_id = 'audit-export-service'
                   AND source_system = 'audit-export'
                   AND source_record_type = 'export_job'
                   AND source_record_id = '%s'
                   AND source_sequence = %d
                   AND expected_event_type = '%s'
                """.formatted(jobId, sequence, eventType);
    }

    private static long expectationCount(Statement statement, String jobId) throws SQLException {
        return scalar(statement, """
                SELECT count(*) FROM audit_source_expectations
                 WHERE source_system = 'audit-export' AND source_record_id = '%s'
                """.formatted(jobId));
    }

    private static DatabaseClient client() {
        ConnectionFactoryOptions options = ConnectionFactoryOptions
                .parse(POSTGRES.getJdbcUrl().replace("jdbc:", "r2dbc:"))
                .mutate()
                .option(USER, POSTGRES.getUsername())
                .option(PASSWORD, POSTGRES.getPassword())
                .build();
        return DatabaseClient.create(ConnectionFactories.get(options));
    }

    private static long scalar(Statement statement, String sql) throws SQLException {
        try (ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }
}
