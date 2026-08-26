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
class PushPromptLabelCleanupV731PostgresTest {

    private static final String PGVECTOR_IMAGE =
            "pgvector/pgvector:pg16@sha256:"
                    + "1d533553fefe4f12e5d80c7b80622ba0c382abb5758856f"
                    + "52983d8789179f0fb";
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>(DockerImageName.parse(PGVECTOR_IMAGE)
                    .asCompatibleSubstituteFor("postgres"))
                    .withDatabaseName("push_quality_v731")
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
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(),
                        POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .outOfOrder(true)
                .validateOnMigrate(false)
                .load();
        assertThat(PushQualityMigrationTestSupport.migrateAllPending(flyway))
                .isPositive();
        flyway.validate();
        seedDuplicateCurrentHeadAndMakeV731Pending();
        assertThat(PushQualityMigrationTestSupport.migrateAllPending(flyway))
                .isEqualTo(1);
        flyway.validate();
        PushQualityMigrationTestSupport.assertRepeatIsNoOp(flyway);
    }

    @AfterAll
    static void stopPostgres() {
        POSTGRES.stop();
    }

    private static void seedDuplicateCurrentHeadAndMakeV731Pending()
            throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("""
                    WITH base AS (
                        SELECT definition.evaluator_code,
                               definition.current_version_id AS base_version_id,
                               definition.definition_revision,
                               version.version_number,
                               version.content_version,
                               version.content_json,
                               version.compiled_prompt,
                               version.model_configuration_json,
                               version.runtime_configuration_json,
                               version.lint_issues_json,
                               replace(
                                   version.compiled_prompt,
                                   'Reason:',
                                   'Reason: Reason:'
                               ) AS duplicate_prompt
                          FROM push_evaluator_template_definitions definition
                          JOIN push_evaluator_template_versions version
                            ON version.id = definition.current_version_id
                         WHERE definition.lifecycle_state = 'ACTIVE'
                           AND definition.current_version_id =
                               definition.production_version_id
                           AND version.compiled_prompt LIKE '%Reason:%'
                           AND version.compiled_prompt NOT LIKE
                               '%Reason: Reason:%'
                         ORDER BY definition.evaluator_code
                         LIMIT 1
                    ), inserted AS (
                        INSERT INTO push_evaluator_template_versions (
                            id, evaluator_code, version_number,
                            base_version_id, content_version, content_json,
                            compiled_prompt, content_digest, prompt_digest,
                            model_configuration_json,
                            runtime_configuration_json, lint_issues_json,
                            idempotency_key_hash, request_fingerprint,
                            created_by, created_at
                        )
                        SELECT gen_random_uuid(), base.evaluator_code,
                               base.version_number + 1, base.base_version_id,
                               base.content_version,
                               jsonb_set(base.content_json,
                                   '{rendererConfiguration,promptTemplate}',
                                   to_jsonb(base.duplicate_prompt), true),
                               base.duplicate_prompt,
                               encode(digest(convert_to(jsonb_set(
                                   base.content_json,
                                   '{rendererConfiguration,promptTemplate}',
                                   to_jsonb(base.duplicate_prompt), true
                               )::text, 'UTF8'), 'sha256'), 'hex'),
                               encode(digest(convert_to('PQEV1', 'UTF8')
                                   || int4send(octet_length(convert_to(
                                       base.duplicate_prompt, 'UTF8')))
                                   || convert_to(base.duplicate_prompt, 'UTF8'),
                                   'sha256'), 'hex'),
                               base.model_configuration_json,
                               base.runtime_configuration_json,
                               base.lint_issues_json,
                               encode(digest(convert_to(
                                   'v731-fixture-idempotency', 'UTF8'
                               ), 'sha256'), 'hex'),
                               encode(digest(convert_to(
                                   'v731-fixture-request', 'UTF8'
                               ), 'sha256'), 'hex'),
                               'prompt-label-v731-fixture',
                               statement_timestamp()
                          FROM base
                        RETURNING id, evaluator_code, base_version_id
                    )
                    UPDATE push_evaluator_template_definitions definition
                       SET current_version_id = inserted.id,
                           production_version_id = inserted.id,
                           definition_revision =
                               definition.definition_revision + 1,
                           updated_by = 'prompt-label-v731-fixture',
                           updated_at = statement_timestamp()
                      FROM inserted
                     WHERE definition.evaluator_code =
                           inserted.evaluator_code
                       AND definition.current_version_id =
                           inserted.base_version_id
                       AND definition.production_version_id =
                           inserted.base_version_id
                    """);
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM push_evaluator_template_definitions definition
                      JOIN push_evaluator_template_versions version
                        ON version.id = definition.current_version_id
                     WHERE version.created_by =
                               'prompt-label-v731-fixture'
                       AND version.compiled_prompt LIKE
                               '%Reason: Reason:%'
                    """)).isEqualTo(1L);
            statement.execute("""
                    DELETE FROM flyway_schema_history
                     WHERE version = '731'
                    """);
        }
    }

    @Test
    void selectedCountEqualsDuplicateBasesAndNoneRemainAfter()
            throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            long selected = scalar(statement, """
                    SELECT count(*) FROM push_evaluator_template_versions
                     WHERE created_by = 'prompt-label-cleanup-v731'
                    """);
            long duplicateBases = scalar(statement, """
                    SELECT count(*)
                      FROM push_evaluator_template_versions successor
                      JOIN push_evaluator_template_versions base
                        ON base.id = successor.base_version_id
                     WHERE successor.created_by = 'prompt-label-cleanup-v731'
                       AND (base.compiled_prompt LIKE '%Reason: Reason:%'
                         OR base.compiled_prompt LIKE '%Evidence: Evidence:%')
                    """);
            assertThat(selected).isEqualTo(1L);
            assertThat(duplicateBases).isEqualTo(selected);
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM push_evaluator_template_definitions definition
                      JOIN push_evaluator_template_versions version
                        ON version.id = definition.current_version_id
                     WHERE definition.lifecycle_state = 'ACTIVE'
                       AND (version.compiled_prompt LIKE '%Reason: Reason:%'
                         OR version.compiled_prompt LIKE '%Evidence: Evidence:%')
                    """)).isZero();
        }
    }

    @Test
    void targetsDifferOnlyByExactLabelsAndAllowedHeadMetadata()
            throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            long selected = scalar(statement, """
                    SELECT count(*) FROM push_evaluator_template_versions
                     WHERE created_by = 'prompt-label-cleanup-v731'
                    """);
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM push_evaluator_template_versions successor
                      JOIN push_evaluator_template_versions base
                        ON base.id = successor.base_version_id
                      JOIN push_evaluator_template_definitions definition
                        ON definition.evaluator_code = successor.evaluator_code
                     WHERE successor.created_by = 'prompt-label-cleanup-v731'
                       AND definition.current_version_id = successor.id
                       AND definition.production_version_id = successor.id
                       AND definition.updated_by = 'prompt-label-cleanup-v731'
                       AND successor.version_number = base.version_number + 1
                       AND successor.compiled_prompt = replace(replace(
                           base.compiled_prompt, 'Reason: Reason:', 'Reason:'
                       ), 'Evidence: Evidence:', 'Evidence:')
                       AND successor.content_json #>>
                           '{rendererConfiguration,promptTemplate}' =
                           successor.compiled_prompt
                       AND (successor.content_json #-
                           '{rendererConfiguration,promptTemplate}')
                           IS NOT DISTINCT FROM (base.content_json #-
                           '{rendererConfiguration,promptTemplate}')
                       AND successor.model_configuration_json
                           IS NOT DISTINCT FROM base.model_configuration_json
                       AND successor.runtime_configuration_json
                           IS NOT DISTINCT FROM base.runtime_configuration_json
                       AND successor.lint_issues_json
                           IS NOT DISTINCT FROM base.lint_issues_json
                    """)).isEqualTo(selected);
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM push_evaluator_template_definitions definition
                     WHERE definition.updated_by = 'prompt-label-cleanup-v731'
                       AND NOT EXISTS (
                           SELECT 1
                             FROM push_evaluator_template_versions successor
                            WHERE successor.id = definition.current_version_id
                              AND successor.created_by =
                                  'prompt-label-cleanup-v731')
                    """)).isZero();
        }
    }

    @Test
    void exactReplacementPreservesDigestsAndScoreLastContract()
            throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM push_evaluator_template_versions successor
                      JOIN push_evaluator_template_versions base
                        ON base.id = successor.base_version_id
                     WHERE successor.created_by = 'prompt-label-cleanup-v731'
                       AND (successor.compiled_prompt <> replace(replace(
                               base.compiled_prompt,
                               'Reason: Reason:', 'Reason:'),
                               'Evidence: Evidence:', 'Evidence:')
                         OR (base.compiled_prompt LIKE '%score%последн%'
                             AND successor.compiled_prompt
                                 NOT LIKE '%score%последн%')
                         OR successor.content_digest <> encode(digest(
                               convert_to(successor.content_json::text, 'UTF8'),
                               'sha256'), 'hex')
                         OR successor.prompt_digest <> encode(digest(
                               convert_to('PQEV1', 'UTF8')
                               || int4send(octet_length(convert_to(
                                   successor.compiled_prompt, 'UTF8')))
                               || convert_to(successor.compiled_prompt, 'UTF8'),
                               'sha256'), 'hex'))
                    """)).isZero();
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
