package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application
        .PushEvaluatorExecutionHistoryPort.ExecutionQuery;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts
        .OutcomeState;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-postgres")
class PostgresPushEvaluatorExecutionHistoryRepositoryTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000401"
    );
    private static final UUID PROFILE_ID = UUID.fromString(
            "20000000-0000-0000-0000-000000000401"
    );
    private static final UUID FAMILY_ID = UUID.fromString(
            "30000000-0000-0000-0000-000000000401"
    );
    private static final UUID RUN_ID = UUID.fromString(
            "40000000-0000-0000-0000-000000000401"
    );
    private static final UUID VERSION_ID = UUID.fromString(
            "50000000-0000-0000-0000-000000000401"
    );
    private static final String CODE = "TOV_FRIENDLY_TONE";
    private static final UUID CURRENT_PROFILE_ID = UUID.fromString(
            "20000000-0000-0000-0000-000000000402"
    );
    private static final UUID CURRENT_RUN_ID = UUID.fromString(
            "40000000-0000-0000-0000-000000000402"
    );
    private static final UUID CURRENT_VERSION_ID = UUID.fromString(
            "50000000-0000-0000-0000-000000000402"
    );
    private static final String CURRENT_CODE = "CLAIM_EXTRACT";
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("push_evaluator_execution_history")
                    .withUsername("qa")
                    .withPassword("qa");

    private static PostgresPushEvaluatorExecutionHistoryRepository repository;

    @BeforeAll
    static void prepareDatabase() throws Exception {
        POSTGRES.start();
        try (Connection connection = jdbc();
             Statement statement = connection.createStatement()) {
            statement.execute("""
                    CREATE TABLE push_evaluation_profiles (
                        id UUID NOT NULL,
                        project_id UUID NOT NULL,
                        name VARCHAR(160) NOT NULL,
                        version INTEGER NOT NULL,
                        PRIMARY KEY (project_id, id, version)
                    )
                    """);
            statement.execute("""
                    CREATE TABLE push_evaluation_runs (
                        id UUID PRIMARY KEY,
                        project_id UUID NOT NULL,
                        profile_id UUID NOT NULL,
                        profile_version INTEGER NOT NULL,
                        status VARCHAR(24) NOT NULL,
                        source_state VARCHAR(24) NOT NULL,
                        verdict VARCHAR(16),
                        total_rows INTEGER NOT NULL,
                        processed_rows INTEGER NOT NULL,
                        started_at TIMESTAMPTZ,
                        completed_at TIMESTAMPTZ,
                        deleted_at TIMESTAMPTZ
                    )
                    """);
            statement.execute("""
                    CREATE TABLE push_profile_publication_snapshots (
                        project_id UUID NOT NULL,
                        profile_id UUID NOT NULL,
                        publication_snapshot_json JSONB NOT NULL,
                        PRIMARY KEY (project_id, profile_id)
                    )
                    """);
            statement.execute("""
                    CREATE TABLE push_evaluator_profile_publications (
                        project_id UUID NOT NULL,
                        profile_id UUID NOT NULL,
                        profile_version BIGINT NOT NULL,
                        evaluator_bindings_json JSONB NOT NULL,
                        PRIMARY KEY (project_id, profile_id, profile_version)
                    )
                    """);
            statement.execute("""
                    CREATE TABLE push_evaluation_profile_version_bindings (
                        project_id UUID NOT NULL,
                        profile_id UUID NOT NULL,
                        profile_family_id UUID NOT NULL,
                        PRIMARY KEY (project_id, profile_id)
                    )
                    """);
            statement.execute("""
                    CREATE TABLE push_evaluation_findings (
                        project_id UUID NOT NULL,
                        run_id UUID NOT NULL,
                        rule_code VARCHAR(120) NOT NULL
                    )
                    """);
            statement.execute("""
                    CREATE TABLE push_evaluation_rows (
                        id UUID PRIMARY KEY,
                        project_id UUID NOT NULL,
                        run_id UUID NOT NULL,
                        display_metrics_json JSONB NOT NULL
                    )
                    """);
            statement.execute("""
                    CREATE TABLE push_row_evaluations (
                        id UUID PRIMARY KEY,
                        project_id UUID NOT NULL,
                        source_run_id UUID NOT NULL
                    )
                    """);
            statement.execute("""
                    CREATE TABLE push_semantic_batches (
                        id UUID PRIMARY KEY,
                        project_id UUID NOT NULL,
                        run_id UUID NOT NULL,
                        expected_references_json JSONB NOT NULL
                    )
                    """);
            statement.execute("""
                    CREATE TABLE push_semantic_stage_attempts (
                        id UUID PRIMARY KEY,
                        project_id UUID NOT NULL,
                        run_id UUID NOT NULL,
                        row_evaluation_id UUID NOT NULL,
                        semantic_batch_id UUID NOT NULL,
                        semantic_task_type VARCHAR(40) NOT NULL,
                        status VARCHAR(32) NOT NULL,
                        prompt_version VARCHAR(160) NOT NULL,
                        input_tokens INTEGER NOT NULL,
                        output_tokens INTEGER NOT NULL,
                        latency_millis BIGINT NOT NULL,
                        started_at TIMESTAMPTZ NOT NULL,
                        completed_at TIMESTAMPTZ
                    )
                    """);
            statement.execute("""
                    CREATE TABLE push_semantic_llm_exchanges (
                        attempt_id UUID PRIMARY KEY,
                        project_id UUID NOT NULL,
                        run_id UUID NOT NULL,
                        model_name VARCHAR(160) NOT NULL,
                        request_text TEXT NOT NULL,
                        response_text TEXT,
                        unavailable_reason VARCHAR(80)
                    )
                    """);
            fixture(statement);
        }
        ConnectionFactory connections = ConnectionFactories.get(
                "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                        + POSTGRES.getPassword() + "@" + POSTGRES.getHost()
                        + ":" + POSTGRES.getMappedPort(5432) + "/"
                        + POSTGRES.getDatabaseName()
        );
        repository = new PostgresPushEvaluatorExecutionHistoryRepository(
                DatabaseClient.create(connections),
                new ObjectMapper().findAndRegisterModules()
        );
    }

    @AfterAll
    static void stopDatabase() {
        POSTGRES.stop();
    }

    @Test
    void readsExactPinnedEvaluatorAndSafeAggregatedRunOutcome() {
        var rows = repository.list(new ExecutionQuery(
                PROJECT_ID,
                CODE,
                2,
                "COMPLETED",
                null,
                null,
                null,
                null,
                null,
                null,
                25
        )).collectList().block();

        assertThat(rows).singleElement().satisfies(row -> {
            assertThat(row.evaluatorVersionId()).isEqualTo(VERSION_ID);
            assertThat(row.evaluatorVersion()).isEqualTo(2);
            assertThat(row.profileFamilyId()).isEqualTo(FAMILY_ID);
            assertThat(row.findingCount()).isEqualTo(1);
            assertThat(row.semanticAttemptCount()).isEqualTo(1);
            assertThat(row.inputTokens()).isEqualTo(11);
            assertThat(row.outputTokens()).isEqualTo(7);
            assertThat(row.outcomeState()).isEqualTo(
                    OutcomeState.VIOLATIONS_FOUND
            );
            assertThat(row.sharedSemanticTrace()).isTrue();
            assertThat(row.sourceState()).isEqualTo("AVAILABLE");
            assertThat(row.runHref()).contains(RUN_ID.toString());
        });
    }

    @Test
    void readsExactVisibleLlmRequestAndFinalResponse() {
        var exchanges = repository.findLlmExchanges(
                PROJECT_ID,
                CODE,
                RUN_ID
        ).collectList().block();

        assertThat(exchanges).singleElement().satisfies(exchange -> {
            assertThat(exchange.model()).isEqualTo("gpt-oss:20b");
            assertThat(exchange.promptVersion()).isEqualTo("prompt-v2");
            assertThat(exchange.llmRequestText())
                    .contains("[system]", "[user]", "Проверь текст");
            assertThat(exchange.llmResponseText())
                    .isEqualTo("{\"violations\":[]}");
            assertThat(exchange.unavailableReason()).isNull();
        });
    }

    @Test
    void readsCurrentV1PublicationWithoutLegacySnapshot() {
        var rows = repository.list(new ExecutionQuery(
                PROJECT_ID,
                CURRENT_CODE,
                1,
                "COMPLETED",
                CURRENT_PROFILE_ID,
                CURRENT_RUN_ID,
                null,
                null,
                null,
                null,
                25
        )).collectList().block();

        assertThat(rows).singleElement().satisfies(row -> {
            assertThat(row.evaluatorVersionId()).isEqualTo(CURRENT_VERSION_ID);
            assertThat(row.evaluatorCode()).isEqualTo(CURRENT_CODE);
            assertThat(row.mechanisms()).containsExactly("LLM");
            assertThat(row.semanticAttemptCount()).isEqualTo(1);
            assertThat(row.latestSemanticAttemptId()).isNotNull();
        });

        assertThat(repository.findLlmExchanges(
                PROJECT_ID,
                CURRENT_CODE,
                CURRENT_RUN_ID
        ).collectList().block()).singleElement().satisfies(exchange -> {
            assertThat(exchange.taskType()).isEqualTo(CURRENT_CODE);
            assertThat(exchange.llmRequestText()).contains("Проверь утверждения");
            assertThat(exchange.llmResponseText()).contains("claims");
        });
    }

    @Test
    void exposesMandatorySystemEvaluatorForCurrentRun() {
        var rows = repository.list(new ExecutionQuery(
                PROJECT_ID,
                "RECIPIENT_ID_EXPOSED",
                null,
                "COMPLETED",
                CURRENT_PROFILE_ID,
                CURRENT_RUN_ID,
                null,
                null,
                null,
                null,
                25
        )).collectList().block();

        assertThat(rows).singleElement().satisfies(row -> {
            assertThat(row.evaluatorVersion()).isEqualTo(1);
            assertThat(row.familyCode()).isEqualTo("PRIVACY");
            assertThat(row.mechanisms()).containsExactly("DETERMINISTIC");
            assertThat(row.semanticAttemptCount()).isZero();
        });
    }

    @Test
    void exposesStoredLlmExchangeForFormerDAndRAndSAndCustomCodes() {
        Map<String, String> expectedMechanisms = Map.of(
                "TOV_TITLE_LENGTH", "DETERMINISTIC",
                "TOV_COUNTRY_CONTEXT", "DETERMINISTIC",
                "TOV_FRIENDLY_TONE", "LLM",
                "CUSTOM_BRAND_VOICE", "LLM"
        );
        Map<String, String> expectedFamilies = Map.of(
                "TOV_TITLE_LENGTH", "LENGTH",
                "TOV_COUNTRY_CONTEXT", "COUNTRY",
                "TOV_FRIENDLY_TONE", "STYLE",
                "CUSTOM_BRAND_VOICE", "CUSTOM_FAMILY"
        );

        expectedMechanisms.forEach((code, expectedMechanism) -> {
            var rows = repository.list(new ExecutionQuery(
                    PROJECT_ID,
                    code,
                    1,
                    "COMPLETED",
                    CURRENT_PROFILE_ID,
                    CURRENT_RUN_ID,
                    null,
                    null,
                    null,
                    null,
                    25
            )).collectList().block();

            assertThat(rows).singleElement().satisfies(row -> {
                assertThat(row.mechanisms())
                        .containsExactly(expectedMechanism);
                assertThat(row.familyCode()).isEqualTo(
                        expectedFamilies.get(code)
                );
                assertThat(row.semanticAttemptCount()).isEqualTo(1);
                assertThat(row.sharedSemanticTrace()).isFalse();
                assertThat(row.outcomeState()).isEqualTo(
                        "CUSTOM_BRAND_VOICE".equals(code)
                                ? OutcomeState.SCORED
                                : OutcomeState.NO_VIOLATIONS
                );
                if ("CUSTOM_BRAND_VOICE".equals(code)) {
                    assertThat(row.resultSchemaVersion()).isEqualTo(
                            "push-evaluator-result-envelope-v2"
                    );
                    assertThat(row.averageScore()).isEqualByComparingTo(
                            "0.666667"
                    );
                    assertThat(row.scoreCoverage()).isEqualByComparingTo(
                            "1"
                    );
                }
            });

            assertThat(repository.findLlmExchanges(
                    PROJECT_ID,
                    code,
                    CURRENT_RUN_ID
            ).collectList().block()).singleElement().satisfies(exchange -> {
                assertThat(exchange.taskType())
                        .isEqualTo("CONFIGURABLE_EVALUATOR_EXECUTE");
                assertThat(exchange.llmRequestText())
                        .isEqualTo("request for " + code);
                assertThat(exchange.llmResponseText())
                        .isEqualTo("{\"outcome\":\"COMPLIANT\","
                                + "\"code\":\"" + code + "\"}");
            });
        });
    }

    private static void fixture(Statement statement) throws Exception {
        Instant started = Instant.parse("2026-08-05T12:00:00Z");
        String payload = """
                {"resolvedEvaluators":[
                  {"evaluatorCode":"TOV_FRIENDLY_TONE","familyCode":"STYLE",
                   "mechanisms":["SEMANTIC"],"versionBinding":{"evaluatorVersionId":"%s","evaluatorVersion":2}},
                  {"evaluatorCode":"TOV_POLITE_TONE","familyCode":"STYLE",
                   "mechanisms":["SEMANTIC"],"versionBinding":{"evaluatorVersionId":"60000000-0000-0000-0000-000000000401","evaluatorVersion":1}}
                ]}
                """.formatted(VERSION_ID).replace("'", "''");
        UUID rowEvaluation = UUID.fromString(
                "70000000-0000-0000-0000-000000000401"
        );
        UUID attempt = UUID.fromString(
                "80000000-0000-0000-0000-000000000401"
        );
        UUID batch = UUID.fromString(
                "81000000-0000-0000-0000-000000000401"
        );
        UUID currentRowEvaluation = UUID.fromString(
                "70000000-0000-0000-0000-000000000402"
        );
        UUID currentAttempt = UUID.fromString(
                "80000000-0000-0000-0000-000000000402"
        );
        UUID currentBatch = UUID.fromString(
                "81000000-0000-0000-0000-000000000402"
        );
        statement.execute("""
                INSERT INTO push_evaluation_profiles(id, project_id, name, version)
                VALUES ('%s', '%s', 'Профиль ToV', 3)
                """.formatted(PROFILE_ID, PROJECT_ID));
        statement.execute("""
                INSERT INTO push_evaluation_profile_version_bindings(
                    project_id, profile_id, profile_family_id
                ) VALUES ('%s', '%s', '%s')
                """.formatted(PROJECT_ID, PROFILE_ID, FAMILY_ID));
        statement.execute("""
                INSERT INTO push_profile_publication_snapshots(
                    project_id, profile_id, publication_snapshot_json
                ) VALUES ('%s', '%s', '%s'::jsonb)
                """.formatted(PROJECT_ID, PROFILE_ID, payload));
        statement.execute("""
                INSERT INTO push_evaluation_runs(
                    id, project_id, profile_id, profile_version, status, source_state, verdict,
                    total_rows, processed_rows, started_at, completed_at
                ) VALUES ('%s', '%s', '%s', 3, 'COMPLETED', 'AVAILABLE', 'REVIEW',
                    10, 10, '%s', '%s')
                """.formatted(
                RUN_ID,
                PROJECT_ID,
                PROFILE_ID,
                started,
                started.plusMillis(450)
        ));
        statement.execute("""
                INSERT INTO push_evaluation_findings(project_id, run_id, rule_code)
                VALUES ('%s', '%s', '%s')
                """.formatted(PROJECT_ID, RUN_ID, CODE));
        statement.execute("""
                INSERT INTO push_row_evaluations(id, project_id, source_run_id)
                VALUES ('%s', '%s', '%s')
                """.formatted(rowEvaluation, PROJECT_ID, RUN_ID));
        statement.execute("""
                INSERT INTO push_semantic_batches(
                    id, project_id, run_id, expected_references_json
                ) VALUES (
                    '%s', '%s', '%s',
                    '[{"itemRef":"tov:row:tov_friendly_tone"},
                      {"itemRef":"tov:row:tov_concise_style"}]'::jsonb
                )
                """.formatted(batch, PROJECT_ID, RUN_ID));
        statement.execute("""
                INSERT INTO push_semantic_stage_attempts(
                    id, project_id, run_id, row_evaluation_id,
                    semantic_batch_id, semantic_task_type, status,
                    prompt_version, input_tokens, output_tokens,
                    latency_millis, started_at, completed_at
                ) VALUES ('%s', '%s', '%s', '%s', '%s',
                    'CONFIGURABLE_EVALUATOR_EXECUTE', 'COMPLETED',
                    'prompt-v2', 11, 7, 321, '%s', '%s')
                """.formatted(
                        attempt,
                        PROJECT_ID,
                        RUN_ID,
                        rowEvaluation,
                        batch,
                        started,
                        started.plusMillis(321)
                ));
        statement.execute("""
                INSERT INTO push_semantic_llm_exchanges(
                    attempt_id, project_id, run_id, model_name,
                    request_text, response_text, unavailable_reason
                ) VALUES ('%s', '%s', '%s', 'gpt-oss:20b',
                    E'[system]\\nПроверь push\\n\\n[user]\\nПроверь текст',
                    '{"violations":[]}', NULL)
                """.formatted(attempt, PROJECT_ID, RUN_ID));
        statement.execute("""
                INSERT INTO push_evaluation_profiles(id, project_id, name, version)
                VALUES ('%s', '%s', 'Текущий профиль', 1)
                """.formatted(CURRENT_PROFILE_ID, PROJECT_ID));
        statement.execute("""
                INSERT INTO push_evaluation_profile_version_bindings(
                    project_id, profile_id, profile_family_id
                ) VALUES ('%s', '%s', '%s')
                """.formatted(PROJECT_ID, CURRENT_PROFILE_ID, FAMILY_ID));
        statement.execute("""
                INSERT INTO push_evaluator_profile_publications(
                    project_id, profile_id, profile_version,
                    evaluator_bindings_json
                ) VALUES (
                    '%s', '%s', 1,
                    '[{"evaluatorCode":"%s","familyCode":"CONTENT_CLAIMS",
                       "taskType":"CLAIM_EXTRACT","evaluatorVersionId":"%s",
                       "evaluatorVersion":1,"definitionDigest":"%s",
                       "executionConfiguration":{"mechanism":"LLM"}},
                      {"evaluatorCode":"TOV_TITLE_LENGTH","familyCode":"LENGTH",
                       "taskType":"CONFIGURABLE_EVALUATOR_EXECUTE",
                       "evaluatorVersionId":"50000000-0000-0000-0000-000000000411",
                       "evaluatorVersion":1,"definitionDigest":"%s",
                       "executionConfiguration":{"mechanism":"DETERMINISTIC"}},
                      {"evaluatorCode":"TOV_COUNTRY_CONTEXT","familyCode":"COUNTRY",
                       "taskType":"CONFIGURABLE_EVALUATOR_EXECUTE",
                       "evaluatorVersionId":"50000000-0000-0000-0000-000000000412",
                       "evaluatorVersion":1,"definitionDigest":"%s",
                       "executionConfiguration":{"mechanism":"DETERMINISTIC"}},
                      {"evaluatorCode":"TOV_FRIENDLY_TONE","familyCode":"STYLE",
                       "taskType":"CONFIGURABLE_EVALUATOR_EXECUTE",
                       "evaluatorVersionId":"50000000-0000-0000-0000-000000000413",
                       "evaluatorVersion":1,"definitionDigest":"%s",
                       "executionConfiguration":{"mechanism":"LLM"}},
                      {"evaluatorCode":"CUSTOM_BRAND_VOICE","familyCode":"CUSTOM_FAMILY",
                       "taskType":"CONFIGURABLE_EVALUATOR_EXECUTE",
                       "evaluatorVersionId":"50000000-0000-0000-0000-000000000414",
                       "evaluatorVersion":1,"definitionDigest":"%s",
                       "executionConfiguration":{"mechanism":"LLM",
                         "output":{"schemaVersion":"configurable-evaluator-score-v2"}}}]'::jsonb
                )
                """.formatted(
                PROJECT_ID, CURRENT_PROFILE_ID, CURRENT_CODE,
                CURRENT_VERSION_ID, "d".repeat(64), "1".repeat(64),
                "2".repeat(64), "3".repeat(64), "4".repeat(64)
        ));
        statement.execute("""
                INSERT INTO push_evaluation_runs(
                    id, project_id, profile_id, profile_version, status,
                    source_state, verdict, total_rows, processed_rows,
                    started_at, completed_at, deleted_at
                ) VALUES (
                    '%s', '%s', '%s', 1, 'COMPLETED', 'AVAILABLE', 'PASS',
                    1, 1, '%s', '%s', NULL
                )
                """.formatted(
                CURRENT_RUN_ID, PROJECT_ID, CURRENT_PROFILE_ID,
                started.plusSeconds(20), started.plusSeconds(22)
        ));
        statement.execute("""
                INSERT INTO push_evaluation_rows(
                    id, project_id, run_id, display_metrics_json
                ) VALUES (
                    '42000000-0000-0000-0000-000000000402',
                    '%s', '%s',
                    '{"evaluatorResults":[{
                      "evaluatorCode":"CUSTOM_BRAND_VOICE",
                      "resultSchemaVersion":"push-evaluator-result-envelope-v2",
                      "status":"COMPLETED","applicability":"APPLICABLE",
                      "executionStatus":"COMPLETED",
                      "rawScore":0.66666666666666666667
                    }]}'::jsonb
                )
                """.formatted(PROJECT_ID, CURRENT_RUN_ID));
        statement.execute("""
                INSERT INTO push_row_evaluations(
                    id, project_id, source_run_id
                ) VALUES ('%s', '%s', '%s')
                """.formatted(currentRowEvaluation, PROJECT_ID, CURRENT_RUN_ID));
        statement.execute("""
                INSERT INTO push_semantic_batches(
                    id, project_id, run_id, expected_references_json
                ) VALUES (
                    '%s', '%s', '%s',
                    '[{"itemRef":"row:claim-extract"}]'::jsonb
                )
                """.formatted(
                currentBatch, PROJECT_ID, CURRENT_RUN_ID
        ));
        statement.execute("""
                INSERT INTO push_semantic_stage_attempts(
                    id, project_id, run_id, row_evaluation_id,
                    semantic_batch_id, semantic_task_type, status,
                    prompt_version, input_tokens, output_tokens,
                    latency_millis, started_at, completed_at
                ) VALUES (
                    '%s', '%s', '%s', '%s', '%s',
                    'CLAIM_EXTRACT', 'COMPLETED', 'claim-v1',
                    9, 4, 120, '%s', '%s'
                )
                """.formatted(
                currentAttempt, PROJECT_ID, CURRENT_RUN_ID,
                currentRowEvaluation, currentBatch,
                started.plusSeconds(20), started.plusSeconds(21)
        ));
        statement.execute("""
                INSERT INTO push_semantic_llm_exchanges(
                    attempt_id, project_id, run_id, model_name,
                    request_text, response_text, unavailable_reason
                ) VALUES (
                    '%s', '%s', '%s', 'gpt-oss:20b',
                    'Проверь утверждения', '{"claims":[]}', NULL
                )
                """.formatted(currentAttempt, PROJECT_ID, CURRENT_RUN_ID));

        insertConfigurableExchange(
                statement, "TOV_TITLE_LENGTH", started.plusSeconds(23)
        );
        insertConfigurableExchange(
                statement, "TOV_COUNTRY_CONTEXT", started.plusSeconds(24)
        );
        insertConfigurableExchange(
                statement, "TOV_FRIENDLY_TONE", started.plusSeconds(25)
        );
        insertConfigurableExchange(
                statement, "CUSTOM_BRAND_VOICE", started.plusSeconds(26)
        );
    }

    private static void insertConfigurableExchange(
            Statement statement,
            String evaluatorCode,
            Instant startedAt
    ) throws Exception {
        UUID rowEvaluation = UUID.nameUUIDFromBytes(
                ("history-row|" + evaluatorCode)
                        .getBytes(StandardCharsets.UTF_8)
        );
        UUID batch = UUID.nameUUIDFromBytes(
                ("history-batch|" + evaluatorCode)
                        .getBytes(StandardCharsets.UTF_8)
        );
        UUID attempt = UUID.nameUUIDFromBytes(
                ("history-attempt|" + evaluatorCode)
                        .getBytes(StandardCharsets.UTF_8)
        );
        statement.execute("""
                INSERT INTO push_row_evaluations(
                    id, project_id, source_run_id
                ) VALUES ('%s', '%s', '%s')
                """.formatted(
                rowEvaluation, PROJECT_ID, CURRENT_RUN_ID
        ));
        statement.execute("""
                INSERT INTO push_semantic_batches(
                    id, project_id, run_id, expected_references_json
                ) VALUES (
                    '%s', '%s', '%s',
                    '[{"itemRef":"configurable:row:%s"}]'::jsonb
                )
                """.formatted(
                batch, PROJECT_ID, CURRENT_RUN_ID,
                evaluatorCode.toLowerCase(java.util.Locale.ROOT)
        ));
        statement.execute("""
                INSERT INTO push_semantic_stage_attempts(
                    id, project_id, run_id, row_evaluation_id,
                    semantic_batch_id, semantic_task_type, status,
                    prompt_version, input_tokens, output_tokens,
                    latency_millis, started_at, completed_at
                ) VALUES (
                    '%s', '%s', '%s', '%s', '%s',
                    'CONFIGURABLE_EVALUATOR_EXECUTE', 'COMPLETED',
                    'stored-v1', 5, 3, 80, '%s', '%s'
                )
                """.formatted(
                attempt, PROJECT_ID, CURRENT_RUN_ID, rowEvaluation, batch,
                startedAt, startedAt.plusMillis(80)
        ));
        statement.execute("""
                INSERT INTO push_semantic_llm_exchanges(
                    attempt_id, project_id, run_id, model_name,
                    request_text, response_text, unavailable_reason
                ) VALUES (
                    '%s', '%s', '%s', 'gpt-oss:20b',
                    'request for %s',
                    '{"outcome":"COMPLIANT","code":"%s"}', NULL
                )
                """.formatted(
                attempt, PROJECT_ID, CURRENT_RUN_ID,
                evaluatorCode, evaluatorCode
        ));
    }

    private static Connection jdbc() throws Exception {
        return DriverManager.getConnection(
                POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(),
                POSTGRES.getPassword()
        );
    }
}
