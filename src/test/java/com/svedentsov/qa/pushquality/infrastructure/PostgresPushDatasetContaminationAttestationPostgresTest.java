package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunPort.ContaminationAttestationCommand;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.ContaminationStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.DatasetRevision;
import com.svedentsov.qa.pushquality.dataset.infrastructure.PostgresPushDatasetTestRunRepository;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

@Tag("push-quality-postgres")
class PostgresPushDatasetContaminationAttestationPostgresTest {

    private static final UUID PROJECT = uuid(1);
    private static final UUID HELD_OUT_DATASET = uuid(2);
    private static final UUID HELD_OUT_REVISION = uuid(3);
    private static final UUID REGRESSION_DATASET = uuid(4);
    private static final UUID REGRESSION_REVISION = uuid(5);
    private static final UUID MUTATION_DATASET = uuid(6);
    private static final UUID MUTATION_REVISION = uuid(7);
    private static final Instant NOW = Instant.parse("2026-08-30T15:00:00Z");
    private static final PostgreSQLContainer<?> POSTGRES =
        new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg16")
                .asCompatibleSubstituteFor("postgres")
        ).withDatabaseName("qa_dataset_contamination")
            .withUsername("qa").withPassword("qa");

    private static PostgresPushDatasetTestRunRepository repository;

    @BeforeAll
    static void prepare() throws SQLException {
        POSTGRES.start();
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
        }
        Flyway flyway = Flyway.configure()
            .dataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(),
                POSTGRES.getPassword()
            )
            .locations("classpath:db/migration").load();
        PushQualityMigrationTestSupport.migrateAllPending(flyway);
        seed();
        ConnectionFactory factory = ConnectionFactories.get(
            "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                + POSTGRES.getPassword() + "@" + POSTGRES.getHost() + ":"
                + POSTGRES.getMappedPort(5432) + "/"
                + POSTGRES.getDatabaseName()
        );
        repository = new PostgresPushDatasetTestRunRepository(
            DatabaseClient.create(factory),
            new ObjectMapper().findAndRegisterModules(),
            new R2dbcTransactionManager(factory)
        );
    }

    @AfterAll
    static void stop() {
        POSTGRES.stop();
    }

    @Test
    void attestationIsIdempotentAppendOnlyAndContaminationIsTerminal()
        throws SQLException {
        ContaminationAttestationCommand clean = command(
            uuid(10), HELD_OUT_DATASET, HELD_OUT_REVISION,
            ContaminationStatus.CLEAN, null, "clean-request", "clean-key"
        );
        DatasetRevision first = repository.attestContamination(clean).block();
        DatasetRevision replay = repository.attestContamination(command(
            uuid(11), HELD_OUT_DATASET, HELD_OUT_REVISION,
            ContaminationStatus.CLEAN, null, "clean-request", "clean-key"
        )).block();

        assertThat(first).isNotNull();
        assertThat(first.contaminationStatus()).isEqualTo(ContaminationStatus.CLEAN);
        assertThat(replay).isNotNull();
        assertThat(replay.contaminationStatus()).isEqualTo(ContaminationStatus.CLEAN);
        assertThat(eventCount()).isOne();

        Throwable idempotencyMismatch = catchThrowable(() -> repository
            .attestContamination(command(
                uuid(12), HELD_OUT_DATASET, HELD_OUT_REVISION,
                ContaminationStatus.CONTAMINATED, "ORACLE_EXPOSURE",
                "different-request", "clean-key"
            )).block());
        assertThat(rootMessage(idempotencyMismatch))
            .contains("PUSH_DATASET_CONTAMINATION_IDEMPOTENCY_CONFLICT");
        assertThat(eventCount()).isOne();

        DatasetRevision contaminated = repository.attestContamination(command(
            uuid(13), HELD_OUT_DATASET, HELD_OUT_REVISION,
            ContaminationStatus.CONTAMINATED, "ORACLE_EXPOSURE",
            "contaminated-request", "contaminated-key"
        )).block();
        assertThat(contaminated).isNotNull();
        assertThat(contaminated.contaminationStatus())
            .isEqualTo(ContaminationStatus.CONTAMINATED);
        assertThat(contaminated.contaminationReasonCode())
            .isEqualTo("ORACLE_EXPOSURE");
        assertThat(eventCount()).isEqualTo(2);

        Throwable terminal = catchThrowable(() -> repository
            .attestContamination(command(
                uuid(14), HELD_OUT_DATASET, HELD_OUT_REVISION,
                ContaminationStatus.CLEAN, null,
                "terminal-request", "terminal-key"
            )).block());
        assertThat(rootMessage(terminal)).contains("terminal or stale");
        assertThat(eventCount()).isEqualTo(2);
    }

    @Test
    void rejectsNonHeldOutAndAllHistoryOrRevisionMutation() throws SQLException {
        Throwable wrongPurpose = catchThrowable(() -> repository
            .attestContamination(command(
                uuid(20), REGRESSION_DATASET, REGRESSION_REVISION,
                ContaminationStatus.CLEAN, null,
                "regression-request", "regression-key"
            )).block());
        assertThat(rootMessage(wrongPurpose))
            .contains("Only HELD_OUT revisions");

        repository.attestContamination(command(
            uuid(21), MUTATION_DATASET, MUTATION_REVISION,
            ContaminationStatus.CLEAN, null,
            "mutation-request", "mutation-key"
        )).block();

        assertSqlRejected("""
            UPDATE push_quality_dataset_revisions
               SET contamination_status = 'CLEAN'
             WHERE id = '%s'
            """.formatted(REGRESSION_REVISION), "append-only");
        assertSqlRejected("""
            DELETE FROM push_evaluator_quality_revision_contamination_events
             WHERE revision_id = '%s'
            """.formatted(MUTATION_REVISION), "append-only");
    }

    @Test
    void rejectsOverlappingAuthoritativeRateCardsEvenAcrossCurrencies()
        throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                INSERT INTO push_evaluator_quality_rate_card_versions (
                    id, provider, model, currency, input_token_rate,
                    output_token_rate, effective_from, effective_until,
                    content_hash, created_by, created_at
                ) VALUES (
                    '%s', 'OLLAMA', 'quality-model', 'USD', 1, 2,
                    '2026-08-01T00:00:00Z', '2026-09-01T00:00:00Z',
                    repeat('d', 64), 'qa-lead', '%s'
                )
                """.formatted(uuid(30), NOW));
        }
        assertSqlRejected("""
            INSERT INTO push_evaluator_quality_rate_card_versions (
                id, provider, model, currency, input_token_rate,
                output_token_rate, effective_from, effective_until,
                content_hash, created_by, created_at
            ) VALUES (
                '%s', 'OLLAMA', 'quality-model', 'EUR', 1, 2,
                '2026-08-15T00:00:00Z', '2026-09-15T00:00:00Z',
                repeat('e', 64), 'qa-lead', '%s'
            )
            """.formatted(uuid(31), NOW), "intervals overlap");
    }

    @Test
    void permitsUnsupportedTaskTypeOnlyAsDraftAndRejectsPublication()
        throws SQLException {
        UUID policyId = uuid(40);
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                INSERT INTO push_evaluator_quality_policy_versions (
                    id, project_id, evaluator_code, version_number, status,
                    task_type, risk_mode, primary_metric, policy_json,
                    content_hash, author_id, created_at
                ) VALUES (
                    '%s', '%s', 'UNSUPPORTED_TASK_FIXTURE', 1, 'DRAFT',
                    'MULTICLASS', 'BALANCED', 'F1', '{}', repeat('f', 64),
                    'qa-lead', '%s'
                )
                """.formatted(policyId, PROJECT, NOW));
        }

        assertSqlRejected("""
            UPDATE push_evaluator_quality_policy_versions
               SET status = 'PUBLISHED', published_at = '%s'
             WHERE id = '%s'
            """.formatted(NOW, policyId),
            "POLICY_TASK_TYPE_NOT_IMPLEMENTED_FAIL_CLOSED");
        assertThat(count("""
            SELECT count(*)
              FROM push_evaluator_quality_policy_versions
             WHERE id = '%s' AND status = 'DRAFT'
            """.formatted(policyId))).isOne();
    }

    private static ContaminationAttestationCommand command(
        UUID id,
        UUID datasetId,
        UUID revisionId,
        ContaminationStatus status,
        String reason,
        String requestSeed,
        String keySeed
    ) {
        return new ContaminationAttestationCommand(
            id, PROJECT, datasetId, revisionId, status, reason,
            "QA evidence review completed", "qa-lead",
            sha(requestSeed), sha(keySeed), NOW
        );
    }

    private static void seed() throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                INSERT INTO test_case_projects(id, name, created_by)
                VALUES ('%s', 'Contamination project', 'qa-lead')
                """.formatted(PROJECT));
            seedDataset(statement, HELD_OUT_DATASET, HELD_OUT_REVISION, "HELD_OUT", 'a');
            seedDataset(statement, REGRESSION_DATASET, REGRESSION_REVISION, "REGRESSION", 'b');
            seedDataset(statement, MUTATION_DATASET, MUTATION_REVISION, "HELD_OUT", 'c');
        }
    }

    private static void seedDataset(
        Statement statement,
        UUID datasetId,
        UUID revisionId,
        String purpose,
        char digest
    ) throws SQLException {
        statement.executeUpdate("""
            INSERT INTO push_quality_datasets (
                id, project_id, name, description, purpose, status, revision,
                created_by, created_at, updated_by, updated_at
            ) VALUES (
                '%s', '%s', 'Dataset %s', '', '%s', 'ACTIVE', 1,
                'qa-lead', '%s', 'qa-lead', '%s'
            )
            """.formatted(datasetId, PROJECT, datasetId, purpose, NOW, NOW));
        statement.executeUpdate("""
            INSERT INTO push_quality_dataset_revisions (
                id, project_id, dataset_id, revision_number, dataset_revision,
                purpose, item_count, content_sha256, created_by, created_at
            ) VALUES (
                '%s', '%s', '%s', 1, 1, '%s', 1, repeat('%s', 64),
                'qa-lead', '%s'
            )
            """.formatted(
                revisionId, PROJECT, datasetId, purpose, digest, NOW
            ));
    }

    private static long eventCount() throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("""
                 SELECT count(*)
                   FROM push_evaluator_quality_revision_contamination_events
                 """)) {
            rows.next();
            return rows.getLong(1);
        }
    }

    private static long count(String sql) throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery(sql)) {
            assertThat(rows.next()).isTrue();
            return rows.getLong(1);
        }
    }

    private static void assertSqlRejected(String sql, String message) {
        Throwable failure = catchThrowable(() -> {
            try (Connection connection = connection();
                 Statement statement = connection.createStatement()) {
                statement.executeUpdate(sql);
            }
        });
        assertThat(rootMessage(failure)).containsIgnoringCase(message);
    }

    private static Connection connection() throws SQLException {
        return DriverManager.getConnection(
            POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()
        );
    }

    private static UUID uuid(int suffix) {
        return UUID.fromString(
            "75300000-0000-0000-0000-%012d".formatted(suffix)
        );
    }

    private static String sha(String seed) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(seed.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    private static String rootMessage(Throwable failure) {
        Throwable current = failure;
        StringBuilder messages = new StringBuilder();
        while (current != null) {
            if (current.getMessage() != null) {
                messages.append(current.getMessage()).append('\n');
            }
            current = current.getCause();
        }
        return messages.toString();
    }
}
