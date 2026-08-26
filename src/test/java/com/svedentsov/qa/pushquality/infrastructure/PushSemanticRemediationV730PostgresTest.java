package com.svedentsov.qa.pushquality.infrastructure;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-postgres")
class PushSemanticRemediationV730PostgresTest {

    private static final String PGVECTOR_IMAGE =
            "pgvector/pgvector:pg16@sha256:"
                    + "1d533553fefe4f12e5d80c7b80622ba0c382abb5758856f"
                    + "52983d8789179f0fb";
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>(
                    DockerImageName.parse(PGVECTOR_IMAGE)
                            .asCompatibleSubstituteFor("postgres")
            )
                    .withDatabaseName("push_quality_v730")
                    .withUsername("qa")
                    .withPassword("qa");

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
    void finalHeadPublishesExactlyFiveCodecBoundImmutableSuccessors()
            throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            try (ResultSet result = statement.executeQuery("""
                    WITH target AS (
                        SELECT successor.*,
                               base.evaluator_code AS base_evaluator_code,
                               base.version_number AS base_version_number,
                               base.compiled_prompt AS base_compiled_prompt,
                               base.content_json AS base_content_json,
                               base.model_configuration_json AS base_model,
                               base.runtime_configuration_json AS base_runtime,
                               base.lint_issues_json AS base_lint,
                               definition.current_version_id,
                               definition.production_version_id,
                               head.id AS head_version_id,
                               head.base_version_id AS head_base_version_id,
                               head.created_by AS head_created_by
                          FROM push_evaluator_template_versions successor
                          LEFT JOIN push_evaluator_template_versions base
                            ON base.id = successor.base_version_id
                          LEFT JOIN push_evaluator_template_definitions definition
                            ON definition.evaluator_code = successor.evaluator_code
                          LEFT JOIN push_evaluator_template_versions head
                            ON head.id = definition.current_version_id
                           AND head.id = definition.production_version_id
                         WHERE successor.created_by =
                                   'semantic-remediation-v730'
                    )
                    SELECT count(*) AS total_count,
                           count(*) FILTER (WHERE
                               evaluator_code IN (
                                   'TOV_PART_INDEPENDENCE',
                                   'TOV_CONCISE_STYLE',
                                   'TOV_SEMANTIC_REDUNDANCY',
                                   'TOV_RUSSIAN_COLLOCATION',
                                   'TOV_FORMAT_FIT'
                               )
                           ) AS code_count,
                           count(*) FILTER (WHERE
                                current_version_id = head_version_id
                                AND production_version_id = head_version_id
                                AND head_base_version_id = id
                                AND head_created_by =
                                    'constructor-linked-prompt-v732'
                                AND version_number = base_version_number + 1
                               AND evaluator_code = base_evaluator_code
                               AND base_version_number >= CASE evaluator_code
                                   WHEN 'TOV_PART_INDEPENDENCE' THEN 13
                                   WHEN 'TOV_CONCISE_STYLE' THEN 14
                                   WHEN 'TOV_SEMANTIC_REDUNDANCY' THEN 4
                                   WHEN 'TOV_RUSSIAN_COLLOCATION' THEN 10
                                   WHEN 'TOV_FORMAT_FIT' THEN 19
                               END
                           ) AS lineage_count,
                           count(*) FILTER (WHERE
                               compiled_prompt <> base_compiled_prompt
                               AND model_configuration_json
                                   IS NOT DISTINCT FROM base_model
                               AND runtime_configuration_json
                                   IS NOT DISTINCT FROM base_runtime
                               AND lint_issues_json
                                   IS NOT DISTINCT FROM base_lint
                               AND content_json #> '{applicability}'
                                   IS NOT DISTINCT FROM
                                   base_content_json #> '{applicability}'
                           ) AS preserved_count,
                           count(*) FILTER (WHERE
                               content_json #>>
                                   '{rendererConfiguration,promptTemplate}' =
                                   compiled_prompt
                               AND content_version =
                                   'push-evaluator-template-content-v4'
                               AND content_json #>> '{contentVersion}' =
                                   content_version
                           ) AS renderer_count,
                           count(*) FILTER (WHERE
                               content_json #>> '{objective}' <> ''
                           ) AS objective_count,
                           count(*) FILTER (WHERE
                               content_json #> '{sourceTrace,sourceClauseIds}' ?
                                   CASE evaluator_code
                                       WHEN 'TOV_PART_INDEPENDENCE' THEN
                                           'SAMOKAT-20260829-V31-DETERMINER-IS-NOT-ANAPHORA'
                                       WHEN 'TOV_CONCISE_STYLE' THEN
                                           'SAMOKAT-20260829-V31-CONCISE-DELETION-INVARIANT'
                                       WHEN 'TOV_SEMANTIC_REDUNDANCY' THEN
                                           'SAMOKAT-20260829-V31-SEMANTIC-NON-EQUIVALENCE'
                                       WHEN 'TOV_RUSSIAN_COLLOCATION' THEN
                                           'SAMOKAT-20260829-V31-COLLOCATION-OWNER-BOUNDARY'
                                       WHEN 'TOV_FORMAT_FIT' THEN
                                           'SAMOKAT-20260829-V31-RUSSIAN-FORMAT-REASON-CONTRACT'
                                   END
                           ) AS clause_count,
                           string_agg(
                               evaluator_code || '=' ||
                                   (content_json #> '{sourceTrace,sourceClauseIds}')::text,
                               '; ' ORDER BY evaluator_code
                           ) AS clause_diagnostic,
                           count(*) FILTER (WHERE
                               content_digest = encode(digest(convert_to(
                                   content_json::text, 'UTF8'
                               ), 'sha256'), 'hex')
                               AND prompt_digest = encode(digest(
                                   convert_to('PQEV1', 'UTF8')
                                   || int4send(octet_length(convert_to(
                                       compiled_prompt, 'UTF8'
                                   )))
                                   || convert_to(compiled_prompt, 'UTF8'),
                                   'sha256'
                               ), 'hex')
                               AND octet_length(convert_to(
                                   compiled_prompt, 'UTF8'
                               )) + 9 <= 16384
                           ) AS codec_count
                      FROM target
                    """)) {
                assertThat(result.next()).isTrue();
                assertThat(result.getLong("total_count")).isEqualTo(5L);
                assertThat(result.getLong("code_count")).isEqualTo(5L);
                assertThat(result.getLong("lineage_count")).isEqualTo(5L);
                assertThat(result.getLong("preserved_count")).isEqualTo(5L);
                assertThat(result.getLong("renderer_count")).isEqualTo(5L);
                assertThat(result.getLong("objective_count")).isEqualTo(5L);
                assertThat(result.getLong("clause_count"))
                        .as(result.getString("clause_diagnostic"))
                        .isEqualTo(5L);
                assertThat(result.getLong("codec_count")).isEqualTo(5L);
                assertThat(result.next()).isFalse();
            }
        }
    }

    @Test
    void finalHeadContainsTheConfirmedSemanticCorrections()
            throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            String part = prompt(statement, "TOV_PART_INDEPENDENCE");
            assertThat(part)
                    .contains("«эта овощная смесь»")
                    .contains("«в этом йогурте»")
                    .contains("Эта овощная смесь подходит для жарки")
                    .doesNotContain("найдите явно названную опору раньше");

            String concise = prompt(statement, "TOV_CONCISE_STYLE");
            assertThat(concise)
                    .contains("Йогурт от простуды")
                    .contains("Краковская колбаса уже в приложении")
                    .contains("Краковская колбаса подходит для гриля")
                    .contains("повтор сценария между полями находится вне области");

            String redundancy = prompt(
                    statement,
                    "TOV_SEMANTIC_REDUNDANCY"
            );
            assertThat(redundancy)
                    .contains("«Без сахара» означает отсутствие сахара вообще")
                    .contains("Запрещено называть их эквивалентными");

            String collocation = prompt(
                    statement,
                    "TOV_RUSSIAN_COLLOCATION"
            );
            assertThat(collocation)
                    .contains("оздоровительное обещание, а не дефект лексической сочетаемости")
                    .contains("минимальную отличающуюся замену")
                    .doesNotContain("Сочный тост из хлеба")
                    .doesNotContain("проверьте, поддержано ли физическое свойство");

            String format = prompt(statement, "TOV_FORMAT_FIT");
            assertThat(format)
                    .contains("«связность», «условия», «понятность», «пригодность»")
                    .contains("Не используйте латинские однобуквенные метки")
                    .doesNotContain("T=")
                    .doesNotContain("C=")
                    .doesNotContain("S=")
                    .doesNotContain("P=")
                    .doesNotContain("Product-first");

            assertThat(new String[]{
                    part,
                    concise,
                    redundancy,
                    collocation,
                    format
            }).allSatisfy(value -> assertThat(value)
                    .startsWith("## Специальные инструкции")
                    .contains("ОТВЕЧАЙТЕ ТОЛЬКО ПО-РУССКИ.")
                    .contains(
                            "поля должны идти в порядке "
                                    + "reason, evidence, score"
                    )
                    .contains("score — последнее поле"));
        }
    }

    private static long scalar(Statement statement, String sql)
            throws SQLException {
        try (ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private static String prompt(Statement statement, String evaluatorCode)
            throws SQLException {
        try (var query = statement.getConnection().prepareStatement("""
                SELECT version.compiled_prompt
                  FROM push_evaluator_template_definitions definition
                  JOIN push_evaluator_template_versions version
                    ON version.id = definition.current_version_id
                   AND version.id = definition.production_version_id
                 WHERE definition.evaluator_code = ?
                """)) {
            query.setString(1, evaluatorCode);
            try (ResultSet result = query.executeQuery()) {
                assertThat(result.next()).isTrue();
                String value = result.getString(1);
                assertThat(result.next()).isFalse();
                return value;
            }
        }
    }
}
