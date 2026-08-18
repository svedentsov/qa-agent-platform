package com.svedentsov.qa.audit.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.audit.application.AuditEventFactory;
import com.svedentsov.qa.audit.application.AuditOperationsMetrics;
import com.svedentsov.qa.audit.application.AuditOperationsSnapshot;
import com.svedentsov.qa.audit.application.AuditReconciliationReport;
import com.svedentsov.qa.audit.application.AuditReconciliationService;
import com.svedentsov.qa.audit.application.AuditRetentionDryRunRequest;
import com.svedentsov.qa.audit.application.AuditRetentionEventProjector;
import com.svedentsov.qa.audit.application.AuditRetentionManifest;
import com.svedentsov.qa.audit.application.AuditRetentionPurgeReceipt;
import com.svedentsov.qa.audit.application.AuditRetentionPurgeRequest;
import com.svedentsov.qa.audit.application.AuditRetentionRepairReport;
import com.svedentsov.qa.audit.application.AuditRetentionRepairService;
import com.svedentsov.qa.audit.application.AuditRetentionService;
import com.svedentsov.qa.audit.application.AuditTrustedContextResolver;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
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

import static io.r2dbc.spi.ConnectionFactoryOptions.PASSWORD;
import static io.r2dbc.spi.ConnectionFactoryOptions.USER;
import static com.svedentsov.qa.audit.testing.AuditPostgresBaseline410Fixture.createSchedulerSourceTables;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class AuditRetentionPostgresTest {

    private static final String RUNTIME_PASSWORD = "runtime-test";
    private static final String QUERY_PASSWORD = "query-test";
    private static final String RETENTION_PASSWORD = "retention-test";

    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform_audit_retention")
            .withUsername("qa")
            .withPassword("qa");

    @BeforeAll
    static void migrate() throws SQLException {
        postgres.start();
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime LOGIN PASSWORD '" + RUNTIME_PASSWORD + "'");
            statement.execute("CREATE ROLE qa_audit_query LOGIN PASSWORD '" + QUERY_PASSWORD + "'");
            statement.execute("CREATE ROLE qa_audit_retention NOLOGIN");
            statement.execute("CREATE ROLE qa_audit_retention_operator LOGIN PASSWORD '" + RETENTION_PASSWORD + "'");
            statement.execute("GRANT CONNECT ON DATABASE " + postgres.getDatabaseName()
                    + " TO qa_runtime, qa_audit_query, qa_audit_retention_operator");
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
        assertThat(flyway.migrate().migrationsExecuted).isGreaterThanOrEqualTo(8);
        flyway.validate();
    }

    @AfterAll
    static void stopPostgres() {
        postgres.stop();
    }

    @Test
    void dryRunPurgeReceiptRepairAndRoleBoundaryAreFailClosed() throws Exception {
        try (Connection owner = postgres.createConnection("");
             Statement statement = owner.createStatement()) {
            statement.executeUpdate("""
                    UPDATE audit_retention_policies
                       SET retain_for = interval '1 day',
                           enabled = true,
                           updated_by = 'security-operations'
                     WHERE retention_class = 'SYSTEM_OPERATION'
                    """);
            insertEvent(statement, "48000000-0000-0000-0000-000000000001", "retention-old-1",
                    "now() - interval '3 days'");
            insertEvent(statement, "48000000-0000-0000-0000-000000000002", "retention-old-2",
                    "now() - interval '2 days'");
            insertEvent(statement, "48000000-0000-0000-0000-000000000003", "retention-recent",
                    "now()");
        }

        AuditRetentionRepository retentionRepository = new AuditRetentionRepository(
                client("qa_audit_retention_operator", RETENTION_PASSWORD)
        );
        DatabaseClient ownerClient = client(postgres.getUsername(), postgres.getPassword());
        ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
        AuditEventFactory eventFactory = new AuditEventFactory(objectMapper, "test");
        PostgresAuditEventStore eventStore = new PostgresAuditEventStore(
                ownerClient, objectMapper, eventFactory
        );
        AuditRetentionEventProjector projector = new AuditRetentionEventProjector(
                eventFactory,
                eventStore,
                new AuditTrustedContextResolver(mock(SecurityContextAccessor.class))
        );
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        AuditOperationsMetrics metrics = new AuditOperationsMetrics(meterRegistry);
        AuditRetentionService service = new AuditRetentionService(
                retentionRepository, projector, metrics
        );

        AuditRetentionManifest manifest = service.dryRun(new AuditRetentionDryRunRequest(
                "SYSTEM_OPERATION", 2, "security-operations", Duration.ofHours(1)
        )).block(Duration.ofSeconds(10));
        assertThat(manifest).isNotNull();
        assertThat(manifest.candidateCount()).isEqualTo(2);
        assertThat(manifest.manifestDigest()).matches("[0-9a-f]{64}");
        assertThat(eventCount()).isEqualTo(3);

        assertRoleCannotExecuteRetention("qa_runtime", RUNTIME_PASSWORD);
        assertRoleCannotExecuteRetention("qa_audit_query", QUERY_PASSWORD);
        assertOperatorCannotDeleteDirectly();
        assertLegacyRetentionRoleCannotDeleteDirectly();

        assertThatThrownBy(() -> service.purge(new AuditRetentionPurgeRequest(
                manifest.manifestId(), "0".repeat(64), manifest.candidateCount(),
                "security-operations", AuditRetentionPurgeRequest.REQUIRED_CONFIRMATION
        )).block(Duration.ofSeconds(10)))
                .isInstanceOf(RuntimeException.class);
        assertThat(eventCount()).isEqualTo(3);

        AuditRetentionPurgeReceipt receipt = service.purge(new AuditRetentionPurgeRequest(
                manifest.manifestId(), manifest.manifestDigest(), manifest.candidateCount(),
                "security-operations", AuditRetentionPurgeRequest.REQUIRED_CONFIRMATION
        )).block(Duration.ofSeconds(10));
        assertThat(receipt).isNotNull();
        assertThat(receipt.deletedCount()).isEqualTo(2);
        assertThat(eventCount()).isEqualTo(2); // recent source + aggregate retention self-event
        assertThat(scalar("SELECT count(*) FROM audit_retention_purge_runs")).isEqualTo(1);
        assertThat(scalar("""
                SELECT count(*) FROM audit_events
                 WHERE event_type = 'audit.retention.completed'
                   AND metadata->>'manifestDigest' = '%s'
                   AND (metadata->>'eventCount')::INTEGER = 2
                """.formatted(manifest.manifestDigest()))).isEqualTo(1);
        assertThat(text("""
                SELECT canonical_payload FROM audit_events
                 WHERE event_type = 'audit.retention.completed'
                """)).doesNotContain(
                "48000000-0000-0000-0000-000000000001",
                "48000000-0000-0000-0000-000000000002"
        );

        assertThatThrownBy(() -> retentionRepository.applyManifest(
                manifest.manifestId(), manifest.manifestDigest(), manifest.candidateCount(),
                "security-operations"
        ).block(Duration.ofSeconds(10)))
                .isInstanceOf(RuntimeException.class);
        assertImmutableArtifactsAndCanonicalStore();

        // Simulate a process crash after the committed purge receipt but before canonical append.
        try (Connection owner = postgres.createConnection("");
             Statement statement = owner.createStatement()) {
            insertEvent(statement, "48000000-0000-0000-0000-000000000004", "retention-old-3",
                    "now() - interval '4 days'");
        }
        AuditRetentionManifest unprojected = retentionRepository.prepareManifest(
                "SYSTEM_OPERATION", 1, "security-operations", Duration.ofHours(1)
        ).block(Duration.ofSeconds(10));
        AuditRetentionPurgeReceipt unprojectedReceipt = retentionRepository.applyManifest(
                unprojected.manifestId(), unprojected.manifestDigest(), 1, "security-operations"
        ).block(Duration.ofSeconds(10));
        assertThat(unprojectedReceipt).isNotNull();

        AuditReconciliationService reconciliation = new AuditReconciliationService(ownerClient);
        ageRuntimeExpectationsThroughControlledTestClock();
        AuditReconciliationReport beforeRepair = reconciliation.reconcile().block(Duration.ofSeconds(10));
        assertThat(beforeRepair).isNotNull();
        assertThat(beforeRepair.missingRetentionCompletionEvents()).isEqualTo(1);
        assertThat(beforeRepair.runtimeCompleteness().expectedEvents()).isEqualTo(2);
        assertThat(beforeRepair.runtimeCompleteness().actualEvents()).isOne();
        assertThat(beforeRepair.runtimeCompleteness().missingEvents()).isOne();
        assertThat(beforeRepair.safeForRetentionReceiptRepair()).isTrue();
        assertThat(beforeRepair.healthy()).isFalse();

        AuditRetentionRepairService repairService = new AuditRetentionRepairService(
                new AuditRetentionReceiptRepository(ownerClient), projector,
                reconciliation, metrics
        );
        AuditRetentionRepairReport repair = repairService.repair(
                1, 10, AuditRetentionRepairService.REQUIRED_CONFIRMATION
        ).block(Duration.ofSeconds(10));
        assertThat(repair).isNotNull();
        assertThat(repair.repaired()).isEqualTo(1);
        assertThat(repair.remainingMissing()).isZero();
        AuditReconciliationReport afterRepair = reconciliation.reconcile().block(Duration.ofSeconds(10));
        assertThat(afterRepair).isNotNull();
        assertThat(afterRepair.runtimeCompleteness().expectedEvents()).isEqualTo(2);
        assertThat(afterRepair.runtimeCompleteness().actualEvents()).isEqualTo(2);
        assertThat(afterRepair.runtimeCompleteness().missingEvents()).isZero();
        assertThat(afterRepair.healthy()).isTrue();

        AuditOperationsSnapshot snapshot = new AuditOperationsRepository(ownerClient)
                .snapshot().block(Duration.ofSeconds(10));
        assertThat(snapshot).isNotNull();
        assertThat(snapshot.integrityMismatches()).isZero();
        assertThat(snapshot.missingRetentionCompletionEvents()).isZero();
        assertThat(snapshot.quarantinedOutbox()).isZero();

        // A policy version change invalidates every previously prepared manifest.
        try (Connection owner = postgres.createConnection("");
             Statement statement = owner.createStatement()) {
            insertEvent(statement, "48000000-0000-0000-0000-000000000005", "retention-old-4",
                    "now() - interval '4 days'");
        }
        AuditRetentionManifest stale = retentionRepository.prepareManifest(
                "SYSTEM_OPERATION", 1, "security-operations", Duration.ofHours(1)
        ).block(Duration.ofSeconds(10));
        try (Connection owner = postgres.createConnection("");
             Statement statement = owner.createStatement()) {
            statement.executeUpdate("""
                    UPDATE audit_retention_policies
                       SET updated_by = 'privacy-owner'
                     WHERE retention_class = 'SYSTEM_OPERATION'
                    """);
        }
        assertThatThrownBy(() -> retentionRepository.applyManifest(
                stale.manifestId(), stale.manifestDigest(), stale.candidateCount(),
                "security-operations"
        ).block(Duration.ofSeconds(10)))
                .isInstanceOf(RuntimeException.class);
        assertThat(scalar("SELECT count(*) FROM audit_events WHERE source_record_id = 'retention-old-4'"))
                .isEqualTo(1);
    }

    private static void assertRoleCannotExecuteRetention(String username, String password) throws SQLException {
        try (Connection connection = java.sql.DriverManager.getConnection(
                postgres.getJdbcUrl(), username, password
        ); Statement statement = connection.createStatement()) {
            assertThatThrownBy(() -> statement.executeQuery("""
                    SELECT * FROM audit_retention_prepare_manifest(
                        'SYSTEM_OPERATION', 1, 'unauthorized-role', interval '1 hour'
                    )
                    """))
                    .isInstanceOf(SQLException.class);
            assertThatThrownBy(() -> statement.executeUpdate(
                    "INSERT INTO audit_retention_manifests DEFAULT VALUES"
            )).isInstanceOf(SQLException.class);
            assertThatThrownBy(() -> statement.executeUpdate(
                    "INSERT INTO audit_retention_purge_runs DEFAULT VALUES"
            )).isInstanceOf(SQLException.class);
        }
    }

    private static void assertOperatorCannotDeleteDirectly() throws SQLException {
        try (Connection connection = java.sql.DriverManager.getConnection(
                postgres.getJdbcUrl(), "qa_audit_retention_operator", RETENTION_PASSWORD
        ); Statement statement = connection.createStatement()) {
            assertThatThrownBy(() -> statement.executeUpdate("DELETE FROM audit_events"))
                    .isInstanceOf(SQLException.class);
            assertThatThrownBy(() -> statement.executeQuery("SELECT canonical_payload FROM audit_events"))
                    .isInstanceOf(SQLException.class);
        }
    }

    private static void assertLegacyRetentionRoleCannotDeleteDirectly() throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("SET ROLE qa_audit_retention");
            try {
                assertThatThrownBy(() -> statement.executeUpdate("DELETE FROM audit_events"))
                        .isInstanceOf(SQLException.class);
            } finally {
                statement.execute("RESET ROLE");
            }
        }
    }

    private static void assertImmutableArtifactsAndCanonicalStore() throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThatThrownBy(() -> statement.executeUpdate(
                    "UPDATE audit_retention_manifests SET requested_by = 'tamper'"
            )).isInstanceOf(SQLException.class).hasMessageContaining("immutable");
            assertThatThrownBy(() -> statement.executeUpdate(
                    "DELETE FROM audit_retention_purge_runs"
            )).isInstanceOf(SQLException.class).hasMessageContaining("immutable");
            assertThatThrownBy(() -> statement.execute("TRUNCATE audit_retention_manifests"))
                    .isInstanceOf(SQLException.class).hasMessageContaining("cannot truncate");
            assertThatThrownBy(() -> statement.execute("TRUNCATE audit_events"))
                    .isInstanceOf(SQLException.class).hasMessageContaining("cannot be truncated");
        }
    }

    private static void ageRuntimeExpectationsThroughControlledTestClock() throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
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

    private static DatabaseClient client(String username, String password) {
        ConnectionFactoryOptions options = ConnectionFactoryOptions
                .parse(postgres.getJdbcUrl().replace("jdbc:", "r2dbc:"))
                .mutate()
                .option(USER, username)
                .option(PASSWORD, password)
                .build();
        ConnectionFactory connectionFactory = ConnectionFactories.get(options);
        return DatabaseClient.create(connectionFactory);
    }

    private static long eventCount() throws SQLException {
        return scalar("SELECT count(*) FROM audit_events");
    }

    private static long scalar(String sql) throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            assertThat(resultSet.next()).isTrue();
            return resultSet.getLong(1);
        }
    }

    private static String text(String sql) throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            assertThat(resultSet.next()).isTrue();
            return resultSet.getString(1);
        }
    }

    private static void insertEvent(
            Statement statement,
            String eventId,
            String sourceRecordId,
            String recordedAtExpression
    ) throws SQLException {
        statement.executeUpdate("""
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
                    '[]'::jsonb, '{}'::jsonb, 'INTERNAL', 'NOT_REQUIRED', 'SYSTEM_OPERATION',
                    '{}', encode(digest(convert_to('{}', 'UTF8'), 'sha256'), 'hex')
                )
                """.formatted(eventId, recordedAtExpression, sourceRecordId));
    }
}
