package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application
    .PushEvaluatorUsageAttributionPort.Command;
import com.svedentsov.qa.pushquality.application
    .PushEvaluatorUsageAttributionPort.WriteDisposition;
import io.r2dbc.spi.ConnectionFactories;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("push-quality-postgres")
class PostgresPushEvaluatorUsageAttributionAdapterPostgresTest {

    private static final UUID PROJECT = uuid(1);
    private static final UUID RUN = uuid(2);
    private static final UUID PROFILE = uuid(3);
    private static final UUID BATCH = uuid(4);
    private static final UUID ATTEMPT = uuid(5);
    private static final UUID VERSION = uuid(6);
    private static final UUID OTHER_VERSION = uuid(7);
    private static final UUID RATE_CARD = uuid(8);
    private static final String CODE = "TOV_NUMBER_NOUN_AGREEMENT";
    private static final String OTHER_CODE = "TOV_INFORMATION_ORDER";
    private static final PostgreSQLContainer<?> POSTGRES =
        new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg16")
                .asCompatibleSubstituteFor("postgres")
        )
            .withDatabaseName("qa_evaluator_usage_attribution")
            .withUsername("qa")
            .withPassword("qa");

    private static PostgresPushEvaluatorUsageAttributionAdapter adapter;

    @BeforeAll
    static void prepare() throws Exception {
        POSTGRES.start();
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            statement.execute("""
                CREATE TABLE push_evaluation_runs (
                    id UUID PRIMARY KEY, project_id UUID NOT NULL,
                    profile_id UUID NOT NULL, profile_version INTEGER NOT NULL,
                    evaluator_test_run_id UUID,config_fingerprint TEXT,input_snapshot_json JSONB
                );
                CREATE TABLE push_evaluator_test_runs (
                    id UUID PRIMARY KEY,project_id UUID NOT NULL,item_count INTEGER,execution_material JSONB,
                    dependency_snapshot JSONB,dependency_fingerprint TEXT
                );
                CREATE TABLE push_evaluator_profile_publications (
                    project_id UUID NOT NULL, profile_id UUID NOT NULL,
                    profile_version INTEGER NOT NULL,
                    evaluator_bindings_json JSONB NOT NULL
                );
                CREATE TABLE push_evaluator_template_versions (
                    id UUID PRIMARY KEY, evaluator_code VARCHAR(120) NOT NULL,
                    version_number INTEGER NOT NULL
                );
                CREATE TABLE push_semantic_stage_attempts (
                    id UUID PRIMARY KEY, project_id UUID NOT NULL,
                    run_id UUID NOT NULL, semantic_batch_id UUID NOT NULL,
                    semantic_task_type VARCHAR(80) NOT NULL,
                    evaluator_version_id UUID,
                    status VARCHAR(32) NOT NULL,
                    started_at TIMESTAMPTZ NOT NULL
                );
                CREATE TABLE push_evaluator_quality_attempt_members (
                    project_id UUID NOT NULL, run_id UUID NOT NULL,
                    attempt_id UUID NOT NULL,
                    evaluator_version_id UUID NOT NULL,
                    allocation_method VARCHAR(80) NOT NULL,
                    allocation_fraction NUMERIC(20,16) NOT NULL,
                    created_at TIMESTAMPTZ NOT NULL,
                    PRIMARY KEY (
                        project_id, run_id, attempt_id, evaluator_version_id
                    )
                );
                CREATE TABLE push_semantic_llm_exchanges (
                    attempt_id UUID PRIMARY KEY, project_id UUID NOT NULL,
                    run_id UUID NOT NULL, semantic_batch_id UUID NOT NULL,
                    semantic_task_type VARCHAR(80) NOT NULL,
                    provider_name VARCHAR(120), model_name VARCHAR(200) NOT NULL,
                    token_usage_confirmed BOOLEAN NOT NULL,
                    input_tokens INTEGER, output_tokens INTEGER
                );
                CREATE TABLE push_evaluator_quality_rate_card_versions (
                    id UUID PRIMARY KEY, provider VARCHAR(120) NOT NULL,
                    model VARCHAR(200) NOT NULL, currency CHAR(3) NOT NULL,
                    effective_from TIMESTAMPTZ NOT NULL,
                    effective_until TIMESTAMPTZ
                );
                CREATE TABLE push_evaluator_quality_attempt_attributions (
                    project_id UUID NOT NULL, run_id UUID NOT NULL,
                    attempt_id UUID NOT NULL, evaluator_version_id UUID NOT NULL,
                    attribution_status VARCHAR(24) NOT NULL,
                    provider VARCHAR(120) NOT NULL,
                    model VARCHAR(200) NOT NULL, currency CHAR(3) NOT NULL,
                    rate_card_version_id UUID, created_at TIMESTAMPTZ NOT NULL,
                    PRIMARY KEY (
                        project_id, run_id, attempt_id, evaluator_version_id
                    )
                );
                """);
            // Actual V783 view over this profile-only scoped baseline. Trigger
            // upgrades and diagnostic branch are exercised on the full schema.
            String bindingMigration=java.nio.file.Files.readString(java.nio.file.Path.of(
                "src/main/resources/db/migration/V783__Bind_diagnostic_semantic_attempts_to_exact_material.sql"));
            statement.execute(bindingMigration.substring(0,bindingMigration.indexOf("-- Rebind only")));
            statement.execute("ALTER TABLE push_evaluator_test_runs ADD COLUMN status TEXT");
        }
        String r2dbcUrl = "r2dbc:postgresql://" + POSTGRES.getUsername()
            + ":" + POSTGRES.getPassword() + "@" + POSTGRES.getHost()
            + ":" + POSTGRES.getMappedPort(5432) + "/"
            + POSTGRES.getDatabaseName();
        adapter = new PostgresPushEvaluatorUsageAttributionAdapter(
            DatabaseClient.create(ConnectionFactories.get(r2dbcUrl)),
            "USD"
        );
    }

    @AfterAll
    static void stop() {
        POSTGRES.stop();
    }

    @BeforeEach
    void reset() throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            statement.execute("""
                TRUNCATE push_evaluator_quality_attempt_attributions,
                    push_evaluator_quality_rate_card_versions,
                    push_semantic_llm_exchanges,
                    push_evaluator_quality_attempt_members,
                    push_semantic_stage_attempts,
                    push_evaluator_template_versions,
                    push_evaluator_profile_publications,
                    push_evaluation_runs
                """);
            seedAuthority(statement, "OLLAMA");
        }
    }

    @Test
    void writesExactRateCardLineageAndAcceptsIdenticalReplay()
        throws SQLException {
        insertRateCard();

        var stored = adapter.recordExactCall(command(VERSION, 28)).block();
        var replayed = adapter.recordExactCall(command(VERSION, 28)).block();
        assertThat(stored).isNotNull();
        assertThat(stored.disposition()).isEqualTo(WriteDisposition.STORED);
        assertThat(stored.tokenUsageConfirmed()).isTrue();
        assertThat(stored.inputTokens()).isEqualTo(111);
        assertThat(stored.outputTokens()).isEqualTo(22);
        assertThat(replayed).isNotNull();
        assertThat(replayed.disposition()).isEqualTo(WriteDisposition.REPLAYED);
        assertThat(replayed.tokenUsageConfirmed()).isTrue();
        assertThat(replayed.inputTokens()).isEqualTo(111);
        assertThat(replayed.outputTokens()).isEqualTo(22);

        assertThat(text("""
            SELECT concat_ws('|', attribution.attribution_status,
                member.allocation_method, member.allocation_fraction,
                attribution.provider, attribution.model,
                btrim(attribution.currency), attribution.rate_card_version_id)
              FROM push_evaluator_quality_attempt_attributions attribution
              JOIN push_evaluator_quality_attempt_members member
                USING (project_id, run_id, attempt_id, evaluator_version_id)
            """)).isEqualTo(
            "EXACT|SINGLE|1.0000000000000000|OLLAMA|"
                + "quality-model|USD|" + RATE_CARD
        );
    }

    @Test
    void recordsTruthfulNotConfiguredWithoutInventingARateCard()
        throws SQLException {
        var stored = adapter.recordExactCall(command(VERSION, 28)).block();
        assertThat(stored).isNotNull();
        assertThat(stored.disposition()).isEqualTo(WriteDisposition.STORED);
        assertThat(stored.tokenUsageConfirmed()).isTrue();
        assertThat(stored.inputTokens()).isEqualTo(111);
        assertThat(stored.outputTokens()).isEqualTo(22);

        assertThat(text("""
            SELECT concat_ws('|', attribution_status, provider, model,
                btrim(currency), rate_card_version_id)
              FROM push_evaluator_quality_attempt_attributions
            """)).isEqualTo(
            "NOT_CONFIGURED|OLLAMA|quality-model|USD"
        );
    }

    @Test
    void cancellationAccountingCannotBorrowProfileAuthorityEvenForAnExistingAttribution() throws SQLException {
        assertThatThrownBy(()->adapter.recordCancelledDiagnosticCall(command(VERSION,28)).block())
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("authority is invalid");
        assertThat(count()).isZero();
        adapter.recordExactCall(command(VERSION,28)).block();
        assertThatThrownBy(()->adapter.recordCancelledDiagnosticCall(command(VERSION,28)).block())
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("authority is invalid");
        assertThat(count()).isOne();
    }

    @Test
    void missingAuthoritativeProviderLeavesNoInventedBridge()
        throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                UPDATE push_semantic_llm_exchanges
                   SET provider_name = NULL
                """);
        }

        var unavailable = adapter.recordExactCall(command(VERSION, 28)).block();
        assertThat(unavailable).isNotNull();
        assertThat(unavailable.disposition())
            .isEqualTo(WriteDisposition.UNAVAILABLE);
        assertThat(unavailable.tokenUsageConfirmed()).isFalse();
        assertThat(count()).isZero();
    }

    @Test
    void conflictingEvaluatorReplayFailsClosed() throws SQLException {
        insertRateCard();
        assertThat(adapter.recordExactCall(command(VERSION, 28)).block()
            .disposition()).isEqualTo(WriteDisposition.STORED);

        assertThatThrownBy(() -> adapter.recordExactCall(new Command(
            PROJECT,
            RUN,
            BATCH,
            ATTEMPT,
            OTHER_CODE,
            "evaluator-version:" + OTHER_VERSION + ":1"
        )).block())
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("authority is invalid");
        assertThat(count()).isOne();
    }

    @Test
    void conflictingVersionLabelReplayFailsClosed() throws SQLException {
        insertRateCard();
        assertThat(adapter.recordExactCall(command(VERSION, 28)).block()
            .disposition()).isEqualTo(WriteDisposition.STORED);

        assertThatThrownBy(() ->
            adapter.recordExactCall(command(VERSION, 29)).block())
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("authority is invalid");
        assertThat(count()).isOne();
    }

    private static void seedAuthority(Statement statement, String provider)
        throws SQLException {
        statement.executeUpdate(("""
            INSERT INTO push_evaluation_runs(
                id, project_id, profile_id, profile_version
            ) VALUES ('%s', '%s', '%s', 1)
            """).formatted(RUN, PROJECT, PROFILE));
        statement.executeUpdate(("""
            INSERT INTO push_evaluator_template_versions(
                id, evaluator_code, version_number
            ) VALUES ('%s', '%s', 28), ('%s', '%s', 1)
            """).formatted(VERSION, CODE, OTHER_VERSION, OTHER_CODE));
        statement.executeUpdate(("""
            INSERT INTO push_evaluator_profile_publications(
                project_id, profile_id, profile_version,
                evaluator_bindings_json
            ) VALUES (
                '%s', '%s', 1,
                '[{"evaluatorCode":"%s","evaluatorVersionId":"%s",
                   "evaluatorVersion":28},
                  {"evaluatorCode":"%s","evaluatorVersionId":"%s",
                   "evaluatorVersion":1}]'
            )
            """).formatted(
            PROJECT, PROFILE, CODE, VERSION, OTHER_CODE, OTHER_VERSION
        ));
        statement.executeUpdate(("""
            INSERT INTO push_semantic_stage_attempts(
                id, project_id, run_id, semantic_batch_id,
                semantic_task_type, evaluator_version_id, status, started_at
            ) VALUES (
                '%s', '%s', '%s', '%s',
                'CONFIGURABLE_EVALUATOR_EXECUTE', '%s', 'RUNNING',
                '2026-08-30T12:00:00Z'
            )
            """).formatted(ATTEMPT, PROJECT, RUN, BATCH, VERSION));
        statement.executeUpdate(("""
            INSERT INTO push_evaluator_quality_attempt_members(
                project_id, run_id, attempt_id, evaluator_version_id,
                allocation_method, allocation_fraction, created_at
            ) VALUES (
                '%s', '%s', '%s', '%s', 'SINGLE', 1,
                '2026-08-30T11:59:59Z'
            )
            """).formatted(PROJECT, RUN, ATTEMPT, VERSION));
        String providerSql = provider == null ? "NULL" : "'" + provider + "'";
        statement.executeUpdate(("""
            INSERT INTO push_semantic_llm_exchanges(
                attempt_id, project_id, run_id, semantic_batch_id,
                semantic_task_type, provider_name, model_name,
                token_usage_confirmed, input_tokens, output_tokens
            ) VALUES (
                '%s', '%s', '%s', '%s',
                'CONFIGURABLE_EVALUATOR_EXECUTE', %s, 'quality-model',
                TRUE, 111, 22
            )
            """).formatted(ATTEMPT, PROJECT, RUN, BATCH, providerSql));
    }

    private static void insertRateCard() throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate(("""
                INSERT INTO push_evaluator_quality_rate_card_versions(
                    id, provider, model, currency,
                    effective_from, effective_until
                ) VALUES (
                    '%s', 'OLLAMA', 'quality-model', 'USD',
                    '2026-08-01T00:00:00Z', NULL
                )
                """).formatted(RATE_CARD));
        }
    }

    private static Command command(UUID versionId, int versionNumber) {
        return new Command(
            PROJECT,
            RUN,
            BATCH,
            ATTEMPT,
            CODE,
            "evaluator-version:" + versionId + ":" + versionNumber
        );
    }

    private static long count() throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("""
                 SELECT count(*)
                   FROM push_evaluator_quality_attempt_attributions
                 """)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private static String text(String sql) throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getString(1);
        }
    }

    private static Connection connection() throws SQLException {
        return DriverManager.getConnection(
            POSTGRES.getJdbcUrl(),
            POSTGRES.getUsername(),
            POSTGRES.getPassword()
        );
    }

    private static UUID uuid(long value) {
        return UUID.fromString(String.format(
            "75300000-0000-0000-0000-%012d",
            value
        ));
    }
}
