package com.svedentsov.qa.pushquality.infrastructure;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("push-quality-postgres")
class PushRowImprovementPlanMigrationPostgresTest {

    private static final String PROJECT_ID =
            "81000000-0000-0000-0000-000000000001";
    private static final String RUN_ID =
            "82000000-0000-0000-0000-000000000001";
    private static final String ORIGIN_ID =
            "83000000-0000-0000-0000-000000000001";
    private static final String CONTENT_ID =
            "84000000-0000-0000-0000-000000000001";
    private static final String ROW_ID =
            "85000000-0000-0000-0000-000000000001";
    private static final String EVALUATION_ID =
            "86000000-0000-0000-0000-000000000001";

    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("qa_push_row_plan_migration")
                    .withUsername("qa")
                    .withPassword("qa");

    @BeforeAll
    static void migrateUpgradePath() throws SQLException {
        POSTGRES.start();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            PushQualityMigrationTestSupport
                    .createChatSourceBindingBaseline(statement);
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
            statement.execute("""
                    CREATE TABLE test_case_projects (
                        id UUID PRIMARY KEY,
                        name VARCHAR(255) NOT NULL,
                        created_by VARCHAR(255) NOT NULL
                    )
                    """);
            statement.executeUpdate("""
                    INSERT INTO test_case_projects(id, name, created_by)
                    VALUES (
                        '%s',
                        'Push row plan migration',
                        'migration-test'
                    )
                    """.formatted(PROJECT_ID));
            PushQualityMigrationPostgresTest.createAuditBaseline(statement);
        }

        Flyway throughV482 = flyway("482");
        throughV482.baseline();
        PushQualityMigrationTestSupport.migrateAllPending(throughV482);
        seedFailedPlaceholder();

        Flyway throughV483 = flyway("483");
        PushQualityMigrationTestSupport.migrateAllPending(throughV483);
        throughV483.validate();
        PushQualityMigrationTestSupport.assertRepeatIsNoOp(throughV483);
    }

    @AfterAll
    static void stopPostgres() {
        POSTGRES.stop();
    }

    @Test
    void migrationBackfillsReadablePlanWithoutChangingLifecycle()
            throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(count(statement, """
                    SELECT count(*)
                      FROM push_row_evaluations
                     WHERE id = '%s'
                       AND status = 'FAILED'
                       AND version = 2
                       AND attempt_count = 1
                       AND failure_code =
                           'ROW_EVALUATION_CONTEXT_NOT_FOUND'
                       AND created_at =
                           TIMESTAMPTZ '2026-07-29T09:58:00Z'
                       AND started_at =
                           TIMESTAMPTZ '2026-07-29T09:59:00Z'
                       AND completed_at =
                           TIMESTAMPTZ '2026-07-29T10:00:00Z'
                       AND improvement_plan_json ->> 'status' =
                           'NOT_AVAILABLE'
                       AND improvement_plan_json ->> 'reasonCode' =
                           'SEMANTIC_EVALUATION_INCOMPLETE'
                       AND improvement_plan_json -> 'summary' =
                           'null'::jsonb
                       AND improvement_plan_json
                           -> 'orderedFindingIds' = '[]'::jsonb
                       AND improvement_plan_json
                           ->> 'generatedRewriteAvailable' = 'false'
                       AND improvement_plan_json ->> 'definitionVersion' =
                           'push-remediation-v1'
                    """.formatted(EVALUATION_ID))).isEqualTo(1L);
        }
    }

    @Test
    void migrationRestoresTerminalImmutabilityGuard() throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(text(statement, """
                    SELECT tgenabled::text
                      FROM pg_trigger
                     WHERE tgrelid = 'push_row_evaluations'::regclass
                       AND tgname =
                           'trg_push_row_evaluations_terminal_immutable'
                       AND NOT tgisinternal
                    """)).isEqualTo("O");

            assertSqlState23514(() -> statement.executeUpdate("""
                    UPDATE push_row_evaluations
                       SET version = version + 1
                     WHERE id = '%s'
                    """.formatted(EVALUATION_ID)));
        }
    }

    @Test
    void tightenedConstraintRejectsEmptyAndSparsePlans()
            throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            assertInvalidClone(
                    statement,
                    "87000000-0000-0000-0000-000000000001",
                    "{}",
                    "d"
            );
            assertInvalidClone(
                    statement,
                    "87000000-0000-0000-0000-000000000002",
                    "{\"status\":\"NOT_AVAILABLE\"}",
                    "e"
            );
        }
    }

    private static void seedFailedPlaceholder() throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    INSERT INTO push_evaluation_runs (
                        id, project_id, owner_id, preflight_status,
                        status, run_type, created_at, uploaded_at
                    ) VALUES (
                        '%s', '%s', 'migration-owner', 'READY',
                        'UPLOADED', 'INITIAL',
                        TIMESTAMPTZ '2026-07-29T09:55:00Z',
                        TIMESTAMPTZ '2026-07-29T09:56:00Z'
                    )
                    """.formatted(RUN_ID, PROJECT_ID));
            statement.executeUpdate("""
                    INSERT INTO push_content_revisions (
                        id, project_id, origin_row_id, content_hash,
                        encrypted_artifact_locator, content_visibility,
                        created_by, created_at, retention_deadline
                    ) VALUES (
                        '%s', '%s', '%s', repeat('a', 64),
                        'pushquality://migration/private-artifact',
                        'AVAILABLE', 'migration-owner',
                        TIMESTAMPTZ '2026-07-29T09:56:00Z',
                        TIMESTAMPTZ '2026-07-30T09:56:00Z'
                    )
                    """.formatted(CONTENT_ID, PROJECT_ID, ORIGIN_ID));
            statement.executeUpdate("""
                    INSERT INTO push_evaluation_rows (
                        id, project_id, run_id, row_number,
                        origin_row_id, user_id_hmac, content_hash,
                        display_metrics_json, created_at, updated_at
                    ) VALUES (
                        '%s', '%s', '%s', 1,
                        '%s', repeat('b', 64), repeat('a', 64),
                        '{}', TIMESTAMPTZ '2026-07-29T09:57:00Z',
                        TIMESTAMPTZ '2026-07-29T09:57:00Z'
                    )
                    """.formatted(ROW_ID, PROJECT_ID, RUN_ID, ORIGIN_ID));
            statement.executeUpdate("""
                    INSERT INTO push_row_evaluations (
                        id, project_id, source_run_id, root_run_id,
                        source_row_id, origin_row_id, content_revision_id,
                        revision_number, trigger, status,
                        contributes_to_batch_verdict, semantic_state,
                        profile_version, rule_version, calibration_status,
                        recommendation_policy_version,
                        improvement_plan_json, semantic_cache_policy,
                        cache_status, attempt_count, version,
                        idempotency_key_hash, request_fingerprint,
                        command_reason, display_metrics_json,
                        requires_human_review, failure_code,
                        created_by, created_at, started_at, completed_at
                    ) VALUES (
                        '%s', '%s', '%s', '%s',
                        '%s', '%s', '%s',
                        1, 'SAME_CONTENT', 'FAILED',
                        FALSE, 'NOT_REQUESTED',
                        1, 'push-rules-v1', 'NOT_APPLICABLE',
                        'push-remediation-v1',
                        '{}'::jsonb, 'BYPASS',
                        'BYPASSED', 1, 2,
                        repeat('c', 64), repeat('d', 64),
                        'USER_REASON_SHA256:%s', '{}',
                        FALSE, 'ROW_EVALUATION_CONTEXT_NOT_FOUND',
                        'migration-owner',
                        TIMESTAMPTZ '2026-07-29T09:58:00Z',
                        TIMESTAMPTZ '2026-07-29T09:59:00Z',
                        TIMESTAMPTZ '2026-07-29T10:00:00Z'
                    )
                    """.formatted(
                    EVALUATION_ID,
                    PROJECT_ID,
                    RUN_ID,
                    RUN_ID,
                    ROW_ID,
                    ORIGIN_ID,
                    CONTENT_ID,
                    "f".repeat(64)
            ));
        }
    }

    private static void assertInvalidClone(
            Statement statement,
            String id,
            String plan,
            String hashCharacter
    ) {
        assertSqlState23514(() -> statement.executeUpdate("""
                INSERT INTO push_row_evaluations (
                    id, project_id, source_run_id, root_run_id,
                    source_row_id, origin_row_id, content_revision_id,
                    revision_number, trigger, status,
                    contributes_to_batch_verdict, semantic_state,
                    profile_version, rule_version, calibration_status,
                    recommendation_policy_version,
                    improvement_plan_json, semantic_cache_policy,
                    cache_status, attempt_count, version,
                    idempotency_key_hash, request_fingerprint,
                    command_reason, display_metrics_json,
                    requires_human_review, failure_code,
                    created_by, created_at, started_at, completed_at
                )
                SELECT
                    '%s', project_id, source_run_id, root_run_id,
                    source_row_id, origin_row_id, content_revision_id,
                    revision_number + 1, trigger, status,
                    contributes_to_batch_verdict, semantic_state,
                    profile_version, rule_version, calibration_status,
                    recommendation_policy_version,
                    '%s'::jsonb, semantic_cache_policy,
                    cache_status, attempt_count, version,
                    repeat('%s', 64), repeat('%s', 64),
                    command_reason, display_metrics_json,
                    requires_human_review, failure_code,
                    created_by, created_at, started_at, completed_at
                  FROM push_row_evaluations
                 WHERE id = '%s'
                """.formatted(
                id,
                plan.replace("'", "''"),
                hashCharacter,
                hashCharacter,
                EVALUATION_ID
        )));
    }

    private static Flyway flyway(String target) {
        var configuration = Flyway.configure()
                .dataSource(
                        POSTGRES.getJdbcUrl(),
                        POSTGRES.getUsername(),
                        POSTGRES.getPassword()
                )
                .locations("classpath:db/migration")
                .baselineVersion("466");
        if (target != null) {
            configuration.target(target);
        }
        return configuration.load();
    }

    private static long count(Statement statement, String sql)
            throws SQLException {
        try (var result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private static String text(Statement statement, String sql)
            throws SQLException {
        try (var result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getString(1);
        }
    }

    private static void assertSqlState23514(SqlWork work) {
        assertThatThrownBy(work::run)
                .isInstanceOfSatisfying(
                        SQLException.class,
                        error -> assertThat(error.getSQLState())
                                .isEqualTo("23514")
                );
    }

    @FunctionalInterface
    private interface SqlWork {
        void run() throws SQLException;
    }
}
