package com.svedentsov.qa.audit.infrastructure;

import com.svedentsov.qa.audit.application.AuditRuntimeCompletenessSnapshot;
import com.svedentsov.qa.audit.application.AuditRuntimeSourceReceiptOwnershipValidator;
import com.svedentsov.qa.shared.audit.spi.AuditRuntimeSourceReceipt;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactoryOptions;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.audit.testing.AuditPostgresBaseline410Fixture.createSchedulerSourceTables;
import static io.r2dbc.spi.ConnectionFactoryOptions.PASSWORD;
import static io.r2dbc.spi.ConnectionFactoryOptions.USER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class AuditRemainingRuntimeSourceReceiptsPostgresTest {

    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform_audit_remaining_runtime")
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
    @Order(1)
    void receiptsCoverEveryRemainingTypeAndReconcileOneToOne() throws Exception {
        Instant occurredAt = Instant.now().minus(Duration.ofMinutes(10));
        List<AuditRuntimeSourceReceipt> receipts = receipts(occurredAt);
        PostgresAuditRuntimeSourceReceiptWriter writer =
                new PostgresAuditRuntimeSourceReceiptWriter(
                        client(), new AuditRuntimeSourceReceiptOwnershipValidator()
                );

        for (AuditRuntimeSourceReceipt receipt : receipts) {
            writer.register(receipt).block(Duration.ofSeconds(10));
        }
        writer.register(receipts.getFirst()).block(Duration.ofSeconds(10));
        AuditRuntimeSourceReceipt first = receipts.getFirst();
        AuditRuntimeSourceReceipt conflictingReplay =
                new AuditRuntimeSourceReceipt(
                        first.producerId(),
                        first.expectedEventType(),
                        first.occurredAt().plusSeconds(1),
                        first.sourceSystem(),
                        first.sourceRecordType(),
                        first.sourceRecordId(),
                        first.sourceSequence()
                );
        assertThatThrownBy(() -> writer.register(conflictingReplay)
                .block(Duration.ofSeconds(10)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(
                        "Runtime source receipt identity was reused"
                );

        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            assertPrivacyMinimalSchema(statement);
            assertThat(scalar(statement, "SELECT count(*) FROM audit_runtime_source_receipts"))
                    .isEqualTo(receipts.size());
            assertThat(scalar(statement, "SELECT count(*) FROM audit_source_expectations"))
                    .isEqualTo(receipts.size());
            assertThat(scalar(statement, """
                    SELECT count(DISTINCT expected_event_type)
                      FROM audit_runtime_source_receipts
                    """)).isEqualTo(11L);
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM audit_runtime_source_receipts receipt
                      JOIN audit_source_expectations expectation
                        ON expectation.source_system = receipt.source_system
                       AND expectation.source_record_type = receipt.source_record_type
                       AND expectation.source_record_id = receipt.source_record_id
                       AND expectation.source_sequence = receipt.source_sequence
                       AND expectation.producer_id = receipt.producer_id
                       AND expectation.expected_event_type = receipt.expected_event_type
                       AND expectation.expected_at = receipt.occurred_at
                    """)).isEqualTo(receipts.size());

            ageExpectations(statement);
            for (AuditRuntimeSourceReceipt receipt : receipts) {
                insertCanonicalEvent(statement, receipt);
            }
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
        assertThat(snapshot.breadthComplete()).isTrue();
        assertThat(snapshot.instrumentedEventTypes()).isEqualTo(58);
        assertThat(snapshot.catalogEventTypes()).isEqualTo(58);
        assertThat(snapshot.expectedEvents()).isEqualTo(receipts.size());
        assertThat(snapshot.actualEvents()).isEqualTo(receipts.size());
        assertThat(snapshot.hasMeasuredViolation()).isFalse();
        assertThat(snapshot.producers().get("authentication-boundary").expectedEvents())
                .isEqualTo(7L);
        assertThat(snapshot.producers().get("authorization-boundary").expectedEvents())
                .isOne();
        assertThat(snapshot.producers().get("system-settings-boundary").expectedEvents())
                .isOne();
        assertThat(snapshot.producers().get("integration-boundary").expectedEvents())
                .isEqualTo(3L);
        assertThat(snapshot.producers().get("audit-sensitive-view-boundary").expectedEvents())
                .isOne();
    }

    @Test
    @Order(2)
    void crossOwnerReceiptIsRejectedWithoutPersistingReceiptOrExpectation() throws Exception {
        AuditRuntimeSourceReceipt invalid = receipt(
                "authentication-boundary", "system.settings.updated",
                Instant.now(), "auth", "login_attempt"
        );
        PostgresAuditRuntimeSourceReceiptWriter writer =
                new PostgresAuditRuntimeSourceReceiptWriter(
                        client(), new AuditRuntimeSourceReceiptOwnershipValidator()
                );

        assertThatThrownBy(() -> writer.register(invalid).block(Duration.ofSeconds(10)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Runtime receipt event type is not owned by producer authentication-boundary");

        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(countBySourceId(statement, "audit_runtime_source_receipts", invalid)).isZero();
            assertThat(countBySourceId(statement, "audit_source_expectations", invalid)).isZero();
        }
    }

    @Test
    @Order(3)
    void receiptAndExpectationRollbackTogetherAndContractsFailClosed() throws Exception {
        AuditRuntimeSourceReceipt rollback = receipt(
                "system-settings-boundary", "system.settings.updated",
                Instant.now(), "settings", "system_settings_mutation"
        );
        try (Connection connection = POSTGRES.createConnection("")) {
            connection.setAutoCommit(false);
            try (Statement statement = connection.createStatement()) {
                insertReceipt(statement, rollback);
                assertThat(countBySourceId(statement, "audit_runtime_source_receipts", rollback))
                        .isOne();
                assertThat(countBySourceId(statement, "audit_source_expectations", rollback))
                        .isOne();
                connection.rollback();
            }
        }
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(countBySourceId(statement, "audit_runtime_source_receipts", rollback))
                    .isZero();
            assertThat(countBySourceId(statement, "audit_source_expectations", rollback))
                    .isZero();

            assertThatThrownBy(() -> statement.executeUpdate("""
                    INSERT INTO audit_runtime_source_receipts (
                        producer_id, expected_event_type, occurred_at,
                        source_system, source_record_type, source_record_id, source_sequence
                    ) VALUES (
                        'authentication-boundary', 'system.settings.updated', now(),
                        'auth', 'login_attempt', gen_random_uuid()::text, 0
                    )
                    """))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("ck_audit_runtime_receipt_contract");

            assertThatThrownBy(() -> statement.executeUpdate("""
                    UPDATE audit_runtime_source_receipts SET occurred_at = occurred_at
                    """))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("append-only");
            assertRoleBoundaries(statement);
        }
    }

    private static List<AuditRuntimeSourceReceipt> receipts(Instant occurredAt) {
        List<AuditRuntimeSourceReceipt> result = new ArrayList<>();
        result.add(receipt("authentication-boundary", "auth.login.succeeded",
                occurredAt, "auth", "login_attempt"));
        result.add(receipt("authentication-boundary", "auth.login.failed",
                occurredAt, "auth", "login_attempt"));
        result.add(receipt("authentication-boundary", "auth.login.throttled",
                occurredAt, "auth", "login_attempt"));
        result.add(receipt("authentication-boundary", "auth.reauthentication.succeeded",
                occurredAt, "auth", "reauthentication_attempt"));
        result.add(receipt("authentication-boundary", "auth.login.failed",
                occurredAt, "auth", "reauthentication_attempt"));
        result.add(receipt("authentication-boundary", "auth.login.throttled",
                occurredAt, "auth", "reauthentication_attempt"));
        result.add(receipt("authentication-boundary", "auth.logout.completed",
                occurredAt, "auth", "logout_request"));
        result.add(receipt("authorization-boundary", "authorization.request.denied",
                occurredAt, "iam", "authorization_decision"));
        result.add(receipt("system-settings-boundary", "system.settings.updated",
                occurredAt, "settings", "system_settings_mutation"));
        result.add(receipt("integration-boundary", "integration.configuration.updated",
                occurredAt, "integration", "integration_configuration_mutation"));
        result.add(receipt("integration-boundary", "integration.delivery.completed",
                occurredAt, "integration", "integration_delivery_attempt"));
        result.add(receipt("integration-boundary", "integration.delivery.failed",
                occurredAt, "integration", "integration_delivery_attempt"));
        result.add(receipt("audit-sensitive-view-boundary", "audit.event.sensitive_viewed",
                occurredAt, "audit-api", "sensitive_view"));
        return List.copyOf(result);
    }

    private static AuditRuntimeSourceReceipt receipt(
            String producerId,
            String eventType,
            Instant occurredAt,
            String sourceSystem,
            String sourceRecordType
    ) {
        return new AuditRuntimeSourceReceipt(
                producerId,
                eventType,
                occurredAt,
                sourceSystem,
                sourceRecordType,
                UUID.randomUUID().toString(),
                0
        );
    }

    private static void assertPrivacyMinimalSchema(Statement statement) throws SQLException {
        assertThat(scalar(statement, """
                SELECT count(*) FROM information_schema.columns
                 WHERE table_schema = 'public'
                   AND table_name = 'audit_runtime_source_receipts'
                   AND column_name IN (
                       'actor_id', 'actor_username', 'target_id', 'target_identifier',
                       'payload', 'metadata', 'summary', 'reason', 'remote_address',
                       'setting_value', 'integration_type'
                   )
                """)).isZero();
    }

    private static void ageExpectations(Statement statement) throws SQLException {
        statement.execute("ALTER TABLE audit_source_expectations DISABLE TRIGGER "
                + "trg_audit_source_expectations_append_only");
        try {
            statement.executeUpdate("""
                    UPDATE audit_source_expectations
                       SET registered_at = clock_timestamp() - interval '10 minutes'
                     WHERE producer_id IN (
                         'authentication-boundary', 'authorization-boundary',
                         'system-settings-boundary', 'integration-boundary',
                         'audit-sensitive-view-boundary'
                     )
                    """);
        } finally {
            statement.execute("ALTER TABLE audit_source_expectations ENABLE TRIGGER "
                    + "trg_audit_source_expectations_append_only");
        }
    }

    private static void insertCanonicalEvent(
            Statement statement,
            AuditRuntimeSourceReceipt receipt
    ) throws SQLException {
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
                    '%s', now(), now(), 'test',
                    'runtime_receipt_fixture', 'SUCCESS', 'INFO', 'audit.runtime.fixture',
                    'SYSTEM', 'runtime-receipt-fixture', 'INSTANCE',
                    '%s', '%s', '%s', %d, 'NATIVE',
                    '[]'::jsonb, '{}'::jsonb, 'INTERNAL', 'NOT_REQUIRED', 'SYSTEM_OPERATION',
                    '{}', encode(digest(convert_to('{}', 'UTF8'), 'sha256'), 'hex')
                )
                """.formatted(
                UUID.randomUUID(),
                receipt.expectedEventType(),
                receipt.occurredAt(),
                receipt.sourceSystem(),
                receipt.sourceRecordType(),
                receipt.sourceRecordId(),
                receipt.sourceSequence()
        ));
    }

    private static void insertReceipt(
            Statement statement,
            AuditRuntimeSourceReceipt receipt
    ) throws SQLException {
        statement.executeUpdate("""
                INSERT INTO audit_runtime_source_receipts (
                    producer_id, expected_event_type, occurred_at,
                    source_system, source_record_type, source_record_id, source_sequence
                ) VALUES ('%s', '%s', '%s', '%s', '%s', '%s', %d)
                """.formatted(
                receipt.producerId(),
                receipt.expectedEventType(),
                receipt.occurredAt(),
                receipt.sourceSystem(),
                receipt.sourceRecordType(),
                receipt.sourceRecordId(),
                receipt.sourceSequence()
        ));
    }

    private static long countBySourceId(
            Statement statement,
            String table,
            AuditRuntimeSourceReceipt receipt
    ) throws SQLException {
        return scalar(statement, "SELECT count(*) FROM " + table
                + " WHERE source_record_id = '" + receipt.sourceRecordId() + "'");
    }

    private static void assertRoleBoundaries(Statement statement) throws SQLException {
        statement.execute("SET ROLE qa_runtime");
        try {
            assertThat(scalar(statement, "SELECT count(*) FROM audit_runtime_source_receipts"))
                    .isPositive();
            assertThatThrownBy(() -> statement.executeUpdate(
                    "UPDATE audit_runtime_source_receipts SET occurred_at = occurred_at"
            )).isInstanceOf(SQLException.class);
            assertThatThrownBy(() -> statement.executeUpdate(
                    "DELETE FROM audit_runtime_source_receipts"
            )).isInstanceOf(SQLException.class);
            assertThatThrownBy(() -> statement.execute("TRUNCATE audit_runtime_source_receipts"))
                    .isInstanceOf(SQLException.class);
        } finally {
            statement.execute("RESET ROLE");
        }

        statement.execute("SET ROLE qa_audit_query");
        try {
            assertThat(scalar(statement, "SELECT count(*) FROM audit_runtime_source_receipts"))
                    .isPositive();
            assertThatThrownBy(() -> statement.executeUpdate("""
                    INSERT INTO audit_runtime_source_receipts (
                        producer_id, expected_event_type, occurred_at,
                        source_system, source_record_type, source_record_id, source_sequence
                    ) VALUES (
                        'system-settings-boundary', 'system.settings.updated', now(),
                        'settings', 'system_settings_mutation', gen_random_uuid()::text, 0
                    )
                    """))
                    .isInstanceOf(SQLException.class);
        } finally {
            statement.execute("RESET ROLE");
        }

        statement.execute("SET ROLE qa_audit_retention");
        try {
            assertThatThrownBy(() -> statement.executeQuery(
                    "SELECT * FROM audit_runtime_source_receipts"
            )).isInstanceOf(SQLException.class);
        } finally {
            statement.execute("RESET ROLE");
        }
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
