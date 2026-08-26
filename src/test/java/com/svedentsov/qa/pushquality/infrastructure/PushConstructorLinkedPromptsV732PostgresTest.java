package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.knuddels.jtokkit.Encodings;
import com.knuddels.jtokkit.api.EncodingType;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptLintValidator;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorRenderer;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorContent;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.IssueSeverity;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import static com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts.MAX_PROMPT_UTF8_BYTES;
import static com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts.PROMPT_TOKEN_BUDGET;
import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-postgres")
class PushConstructorLinkedPromptsV732PostgresTest {

    private static final String PGVECTOR_IMAGE =
        "pgvector/pgvector:pg16@sha256:"
            + "1d533553fefe4f12e5d80c7b80622ba0c382abb5758856f"
            + "52983d8789179f0fb";
    private static final PostgreSQLContainer<?> POSTGRES =
        new PostgreSQLContainer<>(DockerImageName.parse(PGVECTOR_IMAGE)
            .asCompatibleSubstituteFor("postgres"))
            .withDatabaseName("push_quality_v732")
            .withUsername("qa")
            .withPassword("qa");
    private static final ObjectMapper MAPPER =
        new ObjectMapper().findAndRegisterModules();

    @BeforeAll
    static void migrateToFinalHead() throws SQLException {
        POSTGRES.start();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
        }
        Flyway flyway = Flyway.configure()
            .dataSource(
                POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(),
                POSTGRES.getPassword()
            )
            .locations("classpath:db/migration")
            .outOfOrder(true)
            .validateOnMigrate(false)
            .load();
        assertThat(PushQualityMigrationTestSupport.migrateAllPending(flyway))
            .isPositive();
        flyway.validate();
        PushQualityMigrationTestSupport.assertRepeatIsNoOp(flyway);
    }

    @AfterAll
    static void stopPostgres() {
        POSTGRES.stop();
    }

    @Test
    void createsLinkedCodeFreeSuccessorsForTheCompleteActiveLlmCatalog()
        throws Exception {
        PushGlobalEvaluatorRenderer renderer =
            new PushGlobalEvaluatorRenderer();
        PushEvaluatorPromptLintValidator lint =
            new PushEvaluatorPromptLintValidator();
        var encoding = Encodings.newDefaultEncodingRegistry()
            .getEncoding(EncodingType.O200K_BASE.getName())
            .orElseThrow();
        int count = 0;
        int maximumTokens = 0;
        int constructorValues = 0;

        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("""
                 SELECT evaluator_code,
                        content_json::text,
                        runtime_configuration_json::text,
                        compiled_prompt
                   FROM push_evaluator_template_versions
                  WHERE created_by = 'constructor-linked-prompt-v732'
                  ORDER BY evaluator_code
                 """)) {
            while (rows.next()) {
                String evaluatorCode = rows.getString(1);
                GlobalEvaluatorContent content = MAPPER.readValue(
                    rows.getString(2),
                    GlobalEvaluatorContent.class
                );
                RuntimeConfiguration runtime = MAPPER.readValue(
                    rows.getString(3),
                    RuntimeConfiguration.class
                );
                String compiled = rows.getString(4);

                assertThat(content.rendererConfiguration().composedNumeric())
                    .as(evaluatorCode)
                    .isTrue();
                String rendered = renderer.render(
                    evaluatorCode,
                    content,
                    runtime
                );
                assertThat(rendered)
                    .withFailMessage(() -> firstDifference(
                        evaluatorCode,
                        compiled,
                        rendered
                    ))
                    .isEqualTo(compiled);
                assertThat(compiled)
                    .as(evaluatorCode)
                    .doesNotContainPattern("(?:TOV|INSIGHT)_[A-Z0-9_]+")
                    .doesNotContain("{{")
                    .contains(content.objective())
                    .contains(content.numericRubric().metricDefinition())
                    .contains(
                        "поля должны идти в порядке reason, evidence, score"
                    );
                for (ConstructorValue constructorValue : modelFacingValues(
                    content,
                    runtime
                )) {
                    assertThat(compiled)
                        .as(evaluatorCode + " -> " + constructorValue.path())
                        .contains(constructorValue.renderedValue());
                    constructorValues++;
                }
                assertThat(compiled.getBytes(StandardCharsets.UTF_8).length)
                    .as(evaluatorCode)
                    .isLessThanOrEqualTo(MAX_PROMPT_UTF8_BYTES);
                var lintIssues = lint.lint(compiled);
                var lintErrors = lintIssues.stream()
                    .filter(issue -> issue.severity() == IssueSeverity.ERROR)
                    .toList();
                var unsupersededLintErrors = lintErrors.stream()
                    .filter(issue -> !(evaluatorCode.equals(
                        "TOV_PRODUCT_SCENARIO_FIT"
                    ) && issue.code().equals(
                        "PROMPT_REFERENCE_TRANSPORT_FORBIDDEN"
                    )))
                    .toList();
                assertThat(unsupersededLintErrors)
                    .withFailMessage(() -> evaluatorCode + " lint errors: "
                        + unsupersededLintErrors + "\nPrompt line: "
                        + compiled.lines().skip(
                            Math.max(0, unsupersededLintErrors
                                .getFirst().line() - 1L)
                        ).findFirst().orElse("<missing>"))
                    .isEmpty();
                if (evaluatorCode.equals("TOV_PRODUCT_SCENARIO_FIT")) {
                    assertThat(lintErrors)
                        .extracting(issue -> issue.code())
                        .containsExactly(
                            "PROMPT_REFERENCE_TRANSPORT_FORBIDDEN"
                        );
                }
                int tokens = encoding.countTokens(compiled);
                assertThat(tokens)
                    .as(evaluatorCode)
                    .isLessThanOrEqualTo(PROMPT_TOKEN_BUDGET);
                maximumTokens = Math.max(maximumTokens, tokens);
                count++;
            }
        }

        assertThat(count).isBetween(56, 63);
        assertThat(constructorValues)
            .as("every non-empty model-facing constructor value was checked")
            .isGreaterThanOrEqualTo(count * 40);
        assertThat(maximumTokens).isPositive();
    }

    private static List<ConstructorValue> modelFacingValues(
        GlobalEvaluatorContent content,
        RuntimeConfiguration runtime
    ) {
        List<ConstructorValue> values = new ArrayList<>();
        add(values, "objective", content.objective(), false);
        var rubric = content.numericRubric();
        add(values, "numericRubric.judgeRole", rubric.judgeRole(), false);
        add(values, "numericRubric.metricDefinition",
            rubric.metricDefinition(), false);
        add(values, "numericRubric.reasonPolicy",
            rubric.reasonPolicy(), false);
        add(values, "numericRubric.evidencePolicy",
            rubric.evidencePolicy(), false);
        add(values, "rendererConfiguration.additionalInstructions",
            content.rendererConfiguration().additionalInstructions(), false);
        addAll(values, "numericRubric.allowedInputs", rubric.allowedInputs());
        addAll(values, "applicability", content.applicability());
        addAll(values, "numericRubric.procedure", rubric.procedure());
        addAll(values, "numericRubric.highScoreCriteria",
            rubric.highScoreCriteria());
        addAll(values, "numericRubric.lowScoreCriteria",
            rubric.lowScoreCriteria());
        addAll(values, "exclusions", content.exclusions());
        addAll(values, "exceptions", content.exceptions());
        addAll(values, "requiredContext", content.requiredContext());

        for (int index = 0; index < content.examples().size(); index++) {
            var example = content.examples().get(index);
            String path = "examples[" + index + "]";
            add(values, path + ".kind", example.kind().name(), false);
            add(values, path + ".title", example.title(), true);
            add(values, path + ".description", example.description(), true);
            add(values, path + ".expectedScore",
                example.expectedScore().toPlainString(), false);
            add(values, path + ".expectedReason",
                example.expectedReason(), true);
            example.context().forEach((key, value) -> {
                add(values, path + ".context.key", key, true);
                add(values, path + ".context." + key, value, true);
            });
            for (int evidenceIndex = 0;
                 evidenceIndex < example.expectedEvidence().size();
                 evidenceIndex++) {
                var evidence = example.expectedEvidence().get(evidenceIndex);
                String evidencePath = path + ".expectedEvidence["
                    + evidenceIndex + "]";
                add(values, evidencePath + ".field",
                    evidence.field().wireValue(), false);
                add(values, evidencePath + ".exactExcerpt",
                    evidence.exactExcerpt(), true);
            }
        }
        var anchors = runtime.output().scoreScale().anchors();
        for (int index = 0; index < anchors.size(); index++) {
            var anchor = anchors.get(index);
            String path = "runtime.output.scoreScale.anchors[" + index + "]";
            add(values, path + ".value",
                anchor.value().toPlainString(), false);
            add(values, path + ".label", anchor.label(), true);
            add(values, path + ".description", anchor.description(), true);
        }
        return List.copyOf(values);
    }

    private static void addAll(
        List<ConstructorValue> target,
        String path,
        List<String> values
    ) {
        for (int index = 0; index < values.size(); index++) {
            add(target, path + "[" + index + "]", values.get(index), false);
        }
    }

    private static void add(
        List<ConstructorValue> target,
        String path,
        String value,
        boolean escaped
    ) {
        if (value == null || value.isBlank()) {
            return;
        }
        target.add(new ConstructorValue(
            path,
            escaped ? escaped(value) : value
        ));
    }

    private static String escaped(String value) {
        return value
            .replace("\\", "\\\\")
            .replace("\r", "\\r")
            .replace("\n", "\\n")
            .replace("\"", "\\\"");
    }

    private record ConstructorValue(String path, String renderedValue) {
    }

    private static String firstDifference(
        String evaluatorCode,
        String expected,
        String actual
    ) {
        int limit = Math.min(expected.length(), actual.length());
        int index = 0;
        while (index < limit && expected.charAt(index) == actual.charAt(index)) {
            index++;
        }
        int start = Math.max(0, index - 80);
        int expectedEnd = Math.min(expected.length(), index + 160);
        int actualEnd = Math.min(actual.length(), index + 160);
        return evaluatorCode + " renderer mismatch at " + index
            + "\nDB: " + expected.substring(start, expectedEnd)
            + "\nJava: " + actual.substring(start, actualEnd);
    }

    @Test
    void retainsConfirmedSpecializedDecisionBoundaries() throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            assertBoundary(statement, "TOV_PRODUCT_SCENARIO_FIT",
                "%«Подходящих записей нет»%score=0.50%");
            assertBoundary(statement, "TOV_PERSONALIZATION_CONFIDENCE",
                "%Нейтральная функциональная формулировка%");
            assertBoundary(statement, "TOV_SENSITIVE_INFERENCE_DISCLOSURE",
                "%для вашего малыша%");
            assertBoundary(statement, "TOV_INSIGHT_UTILIZATION",
                "%Безопасная абстракция приватных деталей%");
            assertBoundary(statement, "TOV_ALCOHOL_REFERENCE",
                "%подтверждённое название безалкогольного товара%");
        }
    }

    private static void assertBoundary(
        Statement statement,
        String evaluatorCode,
        String pattern
    ) throws SQLException {
        String escapedPattern = pattern.replace("'", "''");
        assertThat(scalar(statement, """
            SELECT count(*)
              FROM push_evaluator_template_definitions definition
              JOIN push_evaluator_template_versions version
                ON version.id = definition.production_version_id
             WHERE definition.evaluator_code = '%s'
               AND version.compiled_prompt LIKE '%s'
            """.formatted(evaluatorCode, escapedPattern)))
            .as(evaluatorCode + " boundary " + pattern)
            .isEqualTo(1L);
    }

    @Test
    void preservesLineageRuntimeModelAndDefinitionMetadata()
        throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            long selected = scalar(statement, """
                SELECT count(*)
                  FROM push_evaluator_template_versions
                 WHERE created_by = 'constructor-linked-prompt-v732'
                """);
            assertThat(scalar(statement, """
                WITH RECURSIVE head_lineage AS (
                    SELECT definition.evaluator_code,
                           head.id AS version_id,
                           head.base_version_id
                      FROM push_evaluator_template_definitions definition
                      JOIN push_evaluator_template_versions head
                        ON head.id = definition.current_version_id
                     WHERE definition.current_version_id =
                               definition.production_version_id
                    UNION ALL
                    SELECT head_lineage.evaluator_code,
                           base.id,
                           base.base_version_id
                      FROM head_lineage
                      JOIN push_evaluator_template_versions base
                        ON base.id = head_lineage.base_version_id
                )
                SELECT count(*)
                  FROM push_evaluator_template_versions successor
                  JOIN push_evaluator_template_versions base
                    ON base.id = successor.base_version_id
                  JOIN push_evaluator_template_definitions definition
                    ON definition.evaluator_code = successor.evaluator_code
                  JOIN head_lineage
                    ON head_lineage.evaluator_code =
                           successor.evaluator_code
                   AND head_lineage.version_id = successor.id
                 WHERE successor.created_by =
                           'constructor-linked-prompt-v732'
                   AND definition.current_version_id = definition.production_version_id
                   AND successor.version_number = base.version_number + 1
                   AND successor.model_configuration_json
                       IS NOT DISTINCT FROM base.model_configuration_json
                   AND successor.runtime_configuration_json
                       IS NOT DISTINCT FROM base.runtime_configuration_json
                   AND successor.runtime_configuration_json->>'mechanism' =
                           'LLM'
                   AND successor.lint_issues_json = '[]'::jsonb
                """)).isEqualTo(selected);
            assertThat(selected).isBetween(56L, 63L);
        }
    }

    private static long scalar(Statement statement, String sql)
        throws SQLException {
        try (ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            long value = result.getLong(1);
            assertThat(result.next()).isFalse();
            return value;
        }
    }
}
