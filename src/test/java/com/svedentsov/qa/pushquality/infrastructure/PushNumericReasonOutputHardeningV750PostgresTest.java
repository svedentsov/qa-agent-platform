package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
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

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-postgres")
class PushNumericReasonOutputHardeningV750PostgresTest {

    private static final String PGVECTOR_IMAGE =
        "pgvector/pgvector:pg16@sha256:"
            + "1d533553fefe4f12e5d80c7b80622ba0c382abb5758856f"
            + "52983d8789179f0fb";
    private static final PostgreSQLContainer<?> POSTGRES =
        new PostgreSQLContainer<>(DockerImageName.parse(PGVECTOR_IMAGE)
            .asCompatibleSubstituteFor("postgres"))
            .withDatabaseName("push_quality_v750")
            .withUsername("qa")
            .withPassword("qa");
    private static final ObjectMapper MAPPER =
        new ObjectMapper().findAndRegisterModules();

    @BeforeAll
    static void migrateToFinalHead() throws Exception {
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
        assertOptionalEvaluatorWasAbsentAndMigrationWasNoop();
        seedNumberNounHeadAndMakeV750Pending();
        assertThat(PushQualityMigrationTestSupport.migrateAllPending(flyway))
            .isEqualTo(1);
        flyway.validate();
        PushQualityMigrationTestSupport.assertRepeatIsNoOp(flyway);
    }

    private static void assertOptionalEvaluatorWasAbsentAndMigrationWasNoop()
        throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(scalar(statement, """
                SELECT count(*)
                  FROM push_evaluator_template_definitions
                 WHERE evaluator_code = 'TOV_NUMBER_NOUN_AGREEMENT'
                """)).isZero();
            assertThat(scalar(statement, """
                SELECT count(*)
                  FROM push_evaluator_template_versions
                 WHERE created_by = 'reason-output-hardening-v750'
                """)).isZero();
        }
    }

    private static void seedNumberNounHeadAndMakeV750Pending()
        throws Exception {
        String contentJson;
        String modelJson;
        String runtimeJson;
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement();
             ResultSet source = statement.executeQuery("""
                 SELECT content_json::text,
                        model_configuration_json::text,
                        runtime_configuration_json::text
                   FROM push_evaluator_template_versions
                  WHERE created_by = 'constructor-linked-prompt-v732'
                    AND content_version =
                        'push-evaluator-template-content-v4'
                  ORDER BY evaluator_code
                  LIMIT 1
                 """)) {
            assertThat(source.next()).isTrue();
            ObjectNode content = (ObjectNode) MAPPER.readTree(
                source.getString(1)
            );
            content.set("examples", legacyExamples());
            contentJson = MAPPER.writeValueAsString(content);
            modelJson = source.getString(2);
            runtimeJson = source.getString(3);
            assertThat(source.next()).isFalse();
        }

        GlobalEvaluatorContent content = MAPPER.readValue(
            contentJson,
            GlobalEvaluatorContent.class
        );
        RuntimeConfiguration runtime = MAPPER.readValue(
            runtimeJson,
            RuntimeConfiguration.class
        );
        String compiledPrompt = new PushGlobalEvaluatorRenderer().render(
            "TOV_NUMBER_NOUN_AGREEMENT",
            content,
            runtime
        );
        UUID versionId = UUID.randomUUID();

        try (Connection connection = POSTGRES.createConnection("")) {
            connection.setAutoCommit(false);
            try (PreparedStatement definition = connection.prepareStatement("""
                INSERT INTO push_evaluator_template_definitions (
                    evaluator_code, family_code, label, description,
                    lifecycle_state, definition_revision,
                    current_version_id, production_version_id,
                    idempotency_key_hash, request_fingerprint,
                    created_by, created_at, updated_by, updated_at
                ) VALUES (
                    'TOV_NUMBER_NOUN_AGREEMENT', 'STYLE',
                    'Согласование числа и существительного',
                    'Проверяет грамматическое согласование числительных.',
                    'DRAFT', 1, NULL, NULL, ?, ?,
                    'v750-postgres-fixture', statement_timestamp(),
                    'v750-postgres-fixture', statement_timestamp()
                )
                """)) {
                definition.setString(1, "a".repeat(64));
                definition.setString(2, "b".repeat(64));
                assertThat(definition.executeUpdate()).isEqualTo(1);
            }
            try (PreparedStatement version = connection.prepareStatement("""
                INSERT INTO push_evaluator_template_versions (
                    id, evaluator_code, version_number, base_version_id,
                    content_version, content_json, compiled_prompt,
                    content_digest, prompt_digest,
                    model_configuration_json, runtime_configuration_json,
                    lint_issues_json, idempotency_key_hash,
                    request_fingerprint, created_by, created_at
                ) VALUES (
                    ?, 'TOV_NUMBER_NOUN_AGREEMENT', 1, NULL,
                    'push-evaluator-template-content-v4', ?::jsonb, ?,
                    ?, ?, ?::jsonb, ?::jsonb, '[]'::jsonb, ?, ?,
                    'constructor-linked-prompt-v732', statement_timestamp()
                )
                """)) {
                version.setObject(1, versionId);
                version.setString(2, contentJson);
                version.setString(3, compiledPrompt);
                version.setString(4, "c".repeat(64));
                version.setString(5, "d".repeat(64));
                version.setString(6, modelJson);
                version.setString(7, runtimeJson);
                version.setString(8, "e".repeat(64));
                version.setString(9, "f".repeat(64));
                assertThat(version.executeUpdate()).isEqualTo(1);
            }
            try (Statement statement = connection.createStatement()) {
                statement.execute("""
                    ALTER TABLE push_evaluator_template_definitions
                    DISABLE TRIGGER trg_push_evaluator_template_definitions_guarded
                    """);
                assertThat(statement.executeUpdate("""
                    UPDATE push_evaluator_template_definitions
                       SET lifecycle_state = 'ACTIVE',
                           current_version_id = '%s',
                           production_version_id = '%s'
                     WHERE evaluator_code = 'TOV_NUMBER_NOUN_AGREEMENT'
                    """.formatted(versionId, versionId))).isEqualTo(1);
                statement.execute("""
                    ALTER TABLE push_evaluator_template_definitions
                    ENABLE TRIGGER trg_push_evaluator_template_definitions_guarded
                    """);
                assertThat(statement.executeUpdate("""
                    DELETE FROM flyway_schema_history WHERE version = '750'
                    """)).isEqualTo(1);
            }
            connection.commit();
        }
    }

    private static ArrayNode legacyExamples() {
        ArrayNode examples = MAPPER.createArrayNode();
        examples.add(numericExample(
            "GOOD",
            "Лук и картошка",
            "Дарим скидку 20% на овощи.",
            "1",
            "«20%»: все релевантные единицы проверки «Согласование числа и существительного» соответствуют критерию; оценка 1."
        ));
        ObjectNode bad = numericExample(
            "BAD",
            "У вас 2 заказов",
            "Используйте их до воскресенья.",
            "0",
            "«2 заказов»: ни одна релевантная единица проверки «Согласование числа и существительного» не соответствует критерию; оценка 0."
        );
        bad.withArray("expectedEvidence").addObject()
            .put("field", "title")
            .put("exactExcerpt", "2 заказов");
        examples.add(bad);
        ObjectNode boundary = numericExample(
            "BOUNDARY",
            "1 заказ и 2 заказа",
            "А ещё 15 заказа.",
            "0.6667",
            "«15 заказа»: часть релевантных единиц проверки «Согласование числа и существительного» соответствует критерию; расчётная оценка 0,6667."
        );
        boundary.withArray("expectedEvidence").addObject()
            .put("field", "description")
            .put("exactExcerpt", "15 заказа");
        examples.add(boundary);
        return examples;
    }

    private static ObjectNode numericExample(
        String kind,
        String title,
        String description,
        String score,
        String reason
    ) {
        ObjectNode example = MAPPER.createObjectNode();
        example.put("kind", kind);
        example.put("title", title);
        example.put("description", description);
        example.set("context", MAPPER.createObjectNode());
        example.putNull("expectedOutcome");
        example.set("expectedReasonCodes", MAPPER.createArrayNode());
        example.set("expectedEvidence", MAPPER.createArrayNode());
        example.put("expectedScore", score);
        example.put("expectedReason", reason);
        return example;
    }

    @AfterAll
    static void stopPostgres() {
        POSTGRES.stop();
    }

    @Test
    void publishesOneRendererExactSuccessorWithUsefulExamples()
        throws Exception {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement();
             ResultSet row = statement.executeQuery("""
                 SELECT successor.content_json::text,
                        successor.runtime_configuration_json::text,
                        successor.compiled_prompt,
                        successor.version_number,
                        base.version_number
                   FROM push_evaluator_template_versions successor
                   JOIN push_evaluator_template_versions base
                     ON base.id = successor.base_version_id
                   JOIN push_evaluator_template_definitions definition
                     ON definition.current_version_id = successor.id
                    AND definition.production_version_id = successor.id
                  WHERE successor.evaluator_code =
                            'TOV_NUMBER_NOUN_AGREEMENT'
                    AND successor.created_by =
                            'reason-output-hardening-v750'
                 """)) {
            assertThat(row.next()).isTrue();
            GlobalEvaluatorContent content = MAPPER.readValue(
                row.getString(1),
                GlobalEvaluatorContent.class
            );
            RuntimeConfiguration runtime = MAPPER.readValue(
                row.getString(2),
                RuntimeConfiguration.class
            );
            String compiledPrompt = row.getString(3);

            assertThat(row.getInt(4)).isEqualTo(row.getInt(5) + 1);
            assertThat(new PushGlobalEvaluatorRenderer().render(
                "TOV_NUMBER_NOUN_AGREEMENT",
                content,
                runtime
            )).isEqualTo(compiledPrompt);
            assertThat(compiledPrompt)
                .contains(
                    "Сочетание «15 минут» согласовано:",
                    "после 2 требуется форма «заказа»",
                    "после 15 требуется форма «заказов»"
                )
                .doesNotContain(
                    "все релевантные единицы проверки "
                        + "«Согласование числа и существительного»",
                    "ни одна релевантная единица проверки "
                        + "«Согласование числа и существительного»",
                    "часть релевантных единиц проверки "
                        + "«Согласование числа и существительного»"
                );
            assertThat(content.examples()).hasSize(3);
            assertThat(content.examples().getFirst().description())
                .isEqualTo("Продукты уже в приложении.");
            assertThat(new PushEvaluatorPromptLintValidator()
                .lint(compiledPrompt))
                .noneMatch(issue -> issue.severity() == IssueSeverity.ERROR);
            assertThat(row.next()).isFalse();
        }
    }

    @Test
    void changesOnlyExamplesAndPreservesRuntimeModelAndLineage()
        throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(scalar(statement, """
                SELECT count(*)
                  FROM push_evaluator_template_versions successor
                  JOIN push_evaluator_template_versions base
                    ON base.id = successor.base_version_id
                  JOIN push_evaluator_template_definitions definition
                    ON definition.evaluator_code = successor.evaluator_code
                 WHERE successor.created_by =
                           'reason-output-hardening-v750'
                   AND successor.evaluator_code =
                           'TOV_NUMBER_NOUN_AGREEMENT'
                   AND successor.version_number = base.version_number + 1
                   AND successor.content_json #- '{examples}' =
                           base.content_json #- '{examples}'
                   AND successor.model_configuration_json IS NOT DISTINCT FROM
                           base.model_configuration_json
                   AND successor.runtime_configuration_json IS NOT DISTINCT FROM
                           base.runtime_configuration_json
                   AND successor.lint_issues_json IS NOT DISTINCT FROM
                           base.lint_issues_json
                   AND definition.current_version_id = successor.id
                   AND definition.production_version_id = successor.id
                   AND definition.updated_by =
                           'reason-output-hardening-v750'
                """)).isEqualTo(1L);
            assertThat(scalar(statement, """
                SELECT count(*)
                  FROM push_evaluator_template_versions
                 WHERE created_by = 'reason-output-hardening-v750'
                """)).isEqualTo(1L);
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
