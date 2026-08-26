package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

@Tag("push-quality-postgres")
class PushEvaluatorQualityRateCardCurrencyV764PostgresTest {

    private static final PostgreSQLContainer<?> POSTGRES =
        new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg16")
                .asCompatibleSubstituteFor("postgres")
        ).withDatabaseName("qa_evaluator_quality_v764_currency")
            .withUsername("qa").withPassword("qa");

    private static final UUID PROJECT = uuid(1);
    private static final UUID RUN = uuid(2);
    private static final UUID BATCH = uuid(3);
    private static final UUID VERSION = uuid(4);
    private static final UUID USD_CARD = uuid(5);
    private static final UUID PRICED_ATTEMPT = uuid(6);
    private static final UUID NO_CARD_ATTEMPT = uuid(7);
    private static final UUID CORRECTLY_PRICED_ATTEMPT = uuid(8);

    @BeforeAll
    static void prepare() throws Exception {
        POSTGRES.start();
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            statement.execute(minimalSchema());
            statement.execute(migration());
            statement.execute("""
                CREATE TRIGGER trg_push_evaluator_quality_attempt_attribution_validate
                    BEFORE INSERT ON push_evaluator_quality_attempt_attributions
                    FOR EACH ROW EXECUTE FUNCTION
                        validate_push_evaluator_quality_attempt_attribution()
                """);
            seedAttempt(statement, PRICED_ATTEMPT, "priced-provider", "model");
            seedAttempt(
                statement, CORRECTLY_PRICED_ATTEMPT,
                "priced-provider", "model"
            );
            seedAttempt(statement, NO_CARD_ATTEMPT, "no-card-provider", "model");
            statement.executeUpdate("""
                INSERT INTO push_evaluator_quality_rate_card_versions (
                    id, provider, model, currency,
                    effective_from, effective_until
                ) VALUES (
                    '%s', 'priced-provider', 'model', 'USD',
                    '2026-08-01T00:00:00Z', NULL
                )
                """.formatted(USD_CARD));
        }
    }

    @AfterAll
    static void stop() {
        POSTGRES.stop();
    }

    @Test
    void rejectsCallerCurrencyThatHidesAnActiveRateCard() {
        Throwable failure = catchThrowable(() -> insertAttribution(
            PRICED_ATTEMPT, "priced-provider", "EUR", null,
            "NOT_CONFIGURED"
        ));

        assertThat(rootMessages(failure))
            .contains("currency does not match authoritative rate card");
        assertThat(countAttributions(PRICED_ATTEMPT)).isZero();
    }

    @Test
    void acceptsConfiguredCurrencyAndPreservesLegitimateNoCardOutcome()
        throws Exception {
        insertAttribution(
            CORRECTLY_PRICED_ATTEMPT, "priced-provider", "USD", USD_CARD,
            "EXACT"
        );
        insertAttribution(
            NO_CARD_ATTEMPT, "no-card-provider", "EUR", null,
            "NOT_CONFIGURED"
        );

        assertThat(attributionStatus(CORRECTLY_PRICED_ATTEMPT))
            .isEqualTo("EXACT:USD");
        assertThat(attributionStatus(NO_CARD_ATTEMPT))
            .isEqualTo("NOT_CONFIGURED:EUR");
    }

    private static void seedAttempt(
        Statement statement,
        UUID attempt,
        String provider,
        String model
    ) throws Exception {
        statement.executeUpdate("""
            INSERT INTO push_semantic_stage_attempts (
                id, project_id, run_id, semantic_batch_id,
                semantic_task_type, started_at
            ) VALUES (
                '%s', '%s', '%s', '%s',
                'CONFIGURABLE_EVALUATOR_EXECUTE', '2026-08-15T12:00:00Z'
            )
            """.formatted(attempt, PROJECT, RUN, BATCH));
        statement.executeUpdate("""
            INSERT INTO push_evaluator_quality_attempt_members (
                project_id, run_id, attempt_id, evaluator_version_id,
                allocation_method, created_at
            ) VALUES (
                '%s', '%s', '%s', '%s', 'SINGLE',
                '2026-08-15T11:59:00Z'
            )
            """.formatted(PROJECT, RUN, attempt, VERSION));
        statement.executeUpdate("""
            INSERT INTO push_semantic_llm_exchanges (
                attempt_id, project_id, run_id, semantic_batch_id,
                semantic_task_type, provider_name, model_name,
                token_usage_confirmed
            ) VALUES (
                '%s', '%s', '%s', '%s',
                'CONFIGURABLE_EVALUATOR_EXECUTE', '%s', '%s', TRUE
            )
            """.formatted(attempt, PROJECT, RUN, BATCH, provider, model));
    }

    private static void insertAttribution(
        UUID attempt,
        String provider,
        String currency,
        UUID rateCard,
        String status
    ) throws Exception {
        String rateCardSql = rateCard == null ? "NULL" : "'" + rateCard + "'";
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                INSERT INTO push_evaluator_quality_attempt_attributions (
                    project_id, run_id, attempt_id, evaluator_version_id,
                    attribution_status, provider, model, currency,
                    rate_card_version_id, created_at
                ) VALUES (
                    '%s', '%s', '%s', '%s', '%s', '%s', 'model', '%s', %s,
                    '2026-08-15T12:00:01Z'
                )
                """.formatted(
                PROJECT, RUN, attempt, VERSION, status, provider, currency,
                rateCardSql
            ));
        }
    }

    private static long countAttributions(UUID attempt) {
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("""
                 SELECT count(*)
                   FROM push_evaluator_quality_attempt_attributions
                  WHERE attempt_id = '%s'
                 """.formatted(attempt))) {
            assertThat(rows.next()).isTrue();
            return rows.getLong(1);
        } catch (Exception failure) {
            throw new AssertionError(failure);
        }
    }

    private static String attributionStatus(UUID attempt) throws Exception {
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("""
                 SELECT attribution_status || ':' || btrim(currency)
                   FROM push_evaluator_quality_attempt_attributions
                  WHERE attempt_id = '%s'
                 """.formatted(attempt))) {
            assertThat(rows.next()).isTrue();
            return rows.getString(1);
        }
    }

    private static String migration() throws Exception {
        try (InputStream input = PushEvaluatorQualityRateCardCurrencyV764PostgresTest.class
            .getResourceAsStream(
                "/db/migration/"
                    + "V764__Reject_evaluator_quality_rate_card_currency_bypass.sql"
            )) {
            assertThat(input).isNotNull();
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String minimalSchema() {
        return """
            CREATE TABLE push_semantic_stage_attempts (
                id UUID PRIMARY KEY,
                project_id UUID NOT NULL,
                run_id UUID NOT NULL,
                semantic_batch_id UUID NOT NULL,
                semantic_task_type VARCHAR(80) NOT NULL,
                started_at TIMESTAMPTZ NOT NULL
            );
            CREATE TABLE push_evaluator_quality_attempt_members (
                project_id UUID NOT NULL,
                run_id UUID NOT NULL,
                attempt_id UUID NOT NULL,
                evaluator_version_id UUID NOT NULL,
                allocation_method VARCHAR(80) NOT NULL,
                created_at TIMESTAMPTZ NOT NULL,
                PRIMARY KEY (
                    project_id, run_id, attempt_id, evaluator_version_id
                )
            );
            CREATE TABLE push_semantic_llm_exchanges (
                attempt_id UUID NOT NULL,
                project_id UUID NOT NULL,
                run_id UUID NOT NULL,
                semantic_batch_id UUID NOT NULL,
                semantic_task_type VARCHAR(80) NOT NULL,
                provider_name VARCHAR(160) NOT NULL,
                model_name VARCHAR(160) NOT NULL,
                token_usage_confirmed BOOLEAN NOT NULL
            );
            CREATE TABLE push_evaluator_quality_rate_card_versions (
                id UUID PRIMARY KEY,
                provider VARCHAR(160) NOT NULL,
                model VARCHAR(160) NOT NULL,
                currency CHAR(3) NOT NULL,
                effective_from TIMESTAMPTZ NOT NULL,
                effective_until TIMESTAMPTZ
            );
            CREATE TABLE push_evaluator_quality_attempt_attributions (
                project_id UUID NOT NULL,
                run_id UUID NOT NULL,
                attempt_id UUID NOT NULL,
                evaluator_version_id UUID NOT NULL,
                attribution_status VARCHAR(24) NOT NULL,
                provider VARCHAR(160) NOT NULL,
                model VARCHAR(160) NOT NULL,
                currency CHAR(3) NOT NULL,
                rate_card_version_id UUID,
                created_at TIMESTAMPTZ NOT NULL,
                PRIMARY KEY (
                    project_id, run_id, attempt_id, evaluator_version_id
                )
            );
            """;
    }

    private static Connection connection() throws Exception {
        return DriverManager.getConnection(
            POSTGRES.getJdbcUrl(), POSTGRES.getUsername(),
            POSTGRES.getPassword()
        );
    }

    private static String rootMessages(Throwable failure) {
        assertThat(failure).isNotNull();
        StringBuilder messages = new StringBuilder();
        for (Throwable current = failure; current != null;
             current = current.getCause()) {
            if (current.getMessage() != null) {
                messages.append(current.getMessage()).append('\n');
            }
        }
        return messages.toString();
    }

    private static UUID uuid(int suffix) {
        return UUID.fromString(String.format(
            "76400000-0000-0000-0000-%012d", suffix
        ));
    }
}
