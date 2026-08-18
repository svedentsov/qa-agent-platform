package com.svedentsov.qa.audit.infrastructure;

import com.svedentsov.qa.audit.application.AuditRuntimeCompletenessSnapshot;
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

import static io.r2dbc.spi.ConnectionFactoryOptions.PASSWORD;
import static io.r2dbc.spi.ConnectionFactoryOptions.USER;
import static com.svedentsov.qa.audit.testing.AuditPostgresBaseline410Fixture.createSchedulerSourceTables;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuditRuntimeCompletenessPostgresTest {

    private static final String IAM_MISSING = "91000000-0000-0000-0000-000000000001";
    private static final String IAM_ACTUAL = "91000000-0000-0000-0000-000000000002";
    private static final String IAM_PENDING = "91000000-0000-0000-0000-000000000003";
    private static final String RETENTION_MANIFEST = "92000000-0000-0000-0000-000000000001";
    private static final String RETENTION_RUN = "92000000-0000-0000-0000-000000000002";

    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform_audit_runtime_completeness")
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
    }

    @AfterAll
    static void stopPostgres() {
        postgres.stop();
    }

    @Test
    void independentSourceExpectationsUseRegistrationWindowAndClassifyEveryDefect() throws SQLException {
        long scheduleTypeMismatchId;
        long scheduleDuplicateId;
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            assertPrivacyMinimalSchema(statement);
            long scheduledJobId = insertScheduledJob(statement);

            statement.executeUpdate("""
                    INSERT INTO iam_security_audit_events (id, occurred_at, event_type, metadata)
                    VALUES
                        ('%s', now() - interval '2 days', 'USER_CREATED', '{}'::jsonb),
                        ('%s', now() - interval '10 minutes', 'USER_PASSWORD_CHANGED', '{}'::jsonb),
                        ('%s', now() - interval '2 days', 'USER_SESSIONS_REVOKED', '{}'::jsonb)
                    """.formatted(IAM_MISSING, IAM_ACTUAL, IAM_PENDING));
            scheduleTypeMismatchId = insertScheduleEvent(statement, scheduledJobId, "future_action");
            scheduleDuplicateId = insertScheduleEvent(statement, scheduledJobId, "complete");
            insertRetentionReceipt(statement);

            assertThat(scalar(statement, "SELECT count(*) FROM audit_source_expectations"))
                    .isEqualTo(6L);
            assertThat(scalar(statement, """
                    SELECT count(*) FROM audit_source_expectations
                     WHERE source_record_id = '%s'
                       AND expected_at < now() - interval '1 day'
                       AND registered_at >= now() - interval '1 minute'
                    """.formatted(IAM_MISSING))).isOne();
            assertThat(text(statement, """
                    SELECT expected_event_type FROM audit_source_expectations
                     WHERE source_system = 'schedule'
                       AND source_record_id = '%s'
                    """.formatted(scheduleTypeMismatchId)))
                    .isEqualTo("system.scheduler.job_failed");
            assertScheduleExpectationCoordinatesAreImmutable(statement, scheduleTypeMismatchId);
            assertThat(scalar(statement, """
                    SELECT count(*) FROM schedule_audit_events WHERE id = %d
                    """.formatted(scheduleTypeMismatchId))).isOne();

            ageMatureFixturesThroughControlledTestClock(statement);
            assertLedgerAndRoleBoundaries(statement);

            insertCanonicalEvent(
                    statement,
                    "93000000-0000-0000-0000-000000000001",
                    "access.user.password_changed",
                    "iam",
                    "iam_security_audit_events",
                    IAM_ACTUAL,
                    0,
                    true
            );
            insertCanonicalEvent(
                    statement,
                    "93000000-0000-0000-0000-000000000002",
                    "system.scheduler.job_started",
                    "schedule",
                    "schedule_audit_events",
                    Long.toString(scheduleTypeMismatchId),
                    0,
                    true
            );

            statement.execute("ALTER TABLE audit_events DROP CONSTRAINT uq_audit_events_source_identity");
            insertCanonicalEvent(
                    statement,
                    "93000000-0000-0000-0000-000000000003",
                    "system.scheduler.job_completed",
                    "schedule",
                    "schedule_audit_events",
                    Long.toString(scheduleDuplicateId),
                    0,
                    true
            );
            insertCanonicalEvent(
                    statement,
                    "93000000-0000-0000-0000-000000000004",
                    "system.scheduler.job_completed",
                    "schedule",
                    "schedule_audit_events",
                    Long.toString(scheduleDuplicateId),
                    0,
                    true
            );

            statement.execute("ALTER TABLE audit_events DROP CONSTRAINT ck_audit_canonical_hash_matches");
            insertCanonicalEvent(
                    statement,
                    "93000000-0000-0000-0000-000000000005",
                    "audit.retention.completed",
                    "audit_retention",
                    "purge_run",
                    RETENTION_RUN,
                    0,
                    false
            );
        }

        Instant observedAt = Instant.now();
        AuditRuntimeCompletenessSnapshot snapshot = new AuditRuntimeCompletenessRepository(client())
                .snapshot(observedAt.minus(Duration.ofHours(1)),
                        observedAt.minus(Duration.ofMinutes(2)), observedAt)
                .block(Duration.ofSeconds(20));

        assertThat(snapshot).isNotNull();
        assertThat(snapshot.probeAvailable()).isTrue();
        assertThat(snapshot.expectedEvents()).isEqualTo(5L);
        assertThat(snapshot.actualEvents()).isOne();
        assertThat(snapshot.missingEvents()).isOne();
        assertThat(snapshot.duplicateEvents()).isOne();
        assertThat(snapshot.eventTypeMismatches()).isOne();
        assertThat(snapshot.integrityMismatches()).isOne();
        assertThat(snapshot.pendingExpectations()).isOne();
        assertThat(snapshot.oldestViolationAgeSeconds()).isGreaterThanOrEqualTo(450L);
        assertThat(snapshot.producers().get("iam-transactional-producer").expectedEvents())
                .as("the backdated source row must remain in the registered_at window")
                .isEqualTo(2L);
    }

    private static void assertScheduleExpectationCoordinatesAreImmutable(
            Statement statement,
            long sourceRecordId
    ) {
        for (String mutation : new String[]{
                "id = id + 1000000",
                "action = 'execute'",
                "created_at = created_at + interval '1 minute'"
        }) {
            assertThatThrownBy(() -> statement.executeUpdate("""
                    UPDATE schedule_audit_events
                       SET %s
                     WHERE id = %d
                    """.formatted(mutation, sourceRecordId)))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("expectation coordinates are immutable");
        }
    }

    private static void assertPrivacyMinimalSchema(Statement statement) throws SQLException {
        assertThat(scalar(statement, """
                SELECT count(*) FROM information_schema.columns
                 WHERE table_schema = 'public'
                   AND table_name = 'audit_source_expectations'
                   AND column_name IN (
                       'actor_id', 'actor_username', 'target_id', 'target_identifier',
                       'payload', 'metadata', 'summary', 'reason'
                   )
                """)).isZero();
    }

    private static long insertScheduledJob(Statement statement) throws SQLException {
        try (ResultSet result = statement.executeQuery("""
                INSERT INTO scheduled_jobs (name, trigger_type, handler_class)
                VALUES ('runtime-completeness-fixture', 'MANUAL', 'fixture.Handler')
                RETURNING id
                """)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private static long insertScheduleEvent(
            Statement statement,
            long scheduledJobId,
            String action
    ) throws SQLException {
        try (ResultSet result = statement.executeQuery("""
                INSERT INTO schedule_audit_events (scheduled_job_id, action, created_at)
                VALUES (%d, '%s', now() - interval '10 minutes')
                RETURNING id
                """.formatted(scheduledJobId, action))) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private static void insertRetentionReceipt(Statement statement) throws SQLException {
        statement.executeUpdate("""
                INSERT INTO audit_retention_manifests (
                    manifest_id, retention_class, policy_version, cutoff_at,
                    candidate_count, candidate_min_recorded_at, candidate_max_recorded_at,
                    manifest_digest, hard_max, requested_by, created_at, expires_at
                ) SELECT
                    '%s', retention_class, policy_version, now() - interval '1 hour',
                    1, now() - interval '2 hours', now() - interval '2 hours',
                    repeat('a', 64), 10, 'runtime-completeness-fixture', now(), now() + interval '1 hour'
                  FROM audit_retention_policies
                 WHERE retention_class = 'SYSTEM_OPERATION'
                """.formatted(RETENTION_MANIFEST));
        statement.executeUpdate("""
                INSERT INTO audit_retention_purge_runs (
                    run_id, manifest_id, retention_class, policy_version, cutoff_at,
                    deleted_count, manifest_digest, executed_by, executed_at
                ) SELECT
                    '%s', manifest_id, retention_class, policy_version, cutoff_at,
                    candidate_count, manifest_digest, 'runtime-completeness-fixture',
                    now() - interval '10 minutes'
                  FROM audit_retention_manifests
                 WHERE manifest_id = '%s'
                """.formatted(RETENTION_RUN, RETENTION_MANIFEST));
    }

    private static void ageMatureFixturesThroughControlledTestClock(Statement statement) throws SQLException {
        statement.execute("ALTER TABLE audit_source_expectations DISABLE TRIGGER "
                + "trg_audit_source_expectations_append_only");
        try {
            statement.executeUpdate("""
                    UPDATE audit_source_expectations
                       SET registered_at = clock_timestamp() - interval '10 minutes'
                     WHERE NOT (source_system = 'iam' AND source_record_id = '%s')
                    """.formatted(IAM_PENDING));
        } finally {
            statement.execute("ALTER TABLE audit_source_expectations ENABLE TRIGGER "
                    + "trg_audit_source_expectations_append_only");
        }
    }

    private static void assertLedgerAndRoleBoundaries(Statement statement) throws SQLException {
        assertThatThrownBy(() -> statement.executeUpdate("""
                UPDATE audit_source_expectations SET expected_event_type = expected_event_type
                """))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("append-only");

        for (String role : new String[]{"qa_runtime", "qa_audit_query"}) {
            statement.execute("SET ROLE " + role);
            try {
                assertThat(scalar(statement, "SELECT count(*) FROM audit_source_expectations"))
                        .isEqualTo(6L);
                assertThatThrownBy(() -> statement.executeUpdate("""
                        INSERT INTO audit_source_expectations (
                            producer_id, expected_event_type, expected_at,
                            source_system, source_record_type, source_record_id, source_sequence
                        ) VALUES (
                            'iam-transactional-producer', 'access.user.created', now(),
                            'iam', 'iam_security_audit_events', 'role-boundary-fixture', 0
                        )
                        """)).isInstanceOf(SQLException.class);
                assertThatThrownBy(() -> statement.executeUpdate("""
                        UPDATE audit_source_expectations SET expected_at = expected_at
                        """)).isInstanceOf(SQLException.class);
                assertThatThrownBy(() -> statement.executeUpdate("""
                        DELETE FROM audit_source_expectations
                        """)).isInstanceOf(SQLException.class);
                assertThatThrownBy(() -> statement.execute("TRUNCATE audit_source_expectations"))
                        .isInstanceOf(SQLException.class);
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

    private static void insertCanonicalEvent(
            Statement statement,
            String eventId,
            String eventType,
            String sourceSystem,
            String sourceRecordType,
            String sourceRecordId,
            long sourceSequence,
            boolean validHash
    ) throws SQLException {
        String hash = validHash
                ? "encode(digest(convert_to('{}', 'UTF8'), 'sha256'), 'hex')"
                : "repeat('0', 64)";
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
                    '%s', '%s', 1, 'SYSTEM_OPERATION',
                    now(), now(), now(), 'test',
                    'runtime_completeness_fixture', 'SUCCESS', 'INFO', 'audit.runtime.fixture',
                    'SYSTEM', 'runtime-completeness-fixture', 'INSTANCE',
                    '%s', '%s', '%s', %d, 'NATIVE',
                    '[]'::jsonb, '{}'::jsonb, 'INTERNAL', 'NOT_REQUIRED', 'SYSTEM_OPERATION',
                    '{}', %s
                )
                """.formatted(
                eventId, eventType, sourceSystem, sourceRecordType, sourceRecordId, sourceSequence, hash
        ));
    }

    private static DatabaseClient client() {
        ConnectionFactoryOptions options = ConnectionFactoryOptions
                .parse(postgres.getJdbcUrl().replace("jdbc:", "r2dbc:"))
                .mutate()
                .option(USER, postgres.getUsername())
                .option(PASSWORD, postgres.getPassword())
                .build();
        return DatabaseClient.create(ConnectionFactories.get(options));
    }

    private static long scalar(Statement statement, String sql) throws SQLException {
        try (ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private static String text(Statement statement, String sql) throws SQLException {
        try (ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getString(1);
        }
    }
}
