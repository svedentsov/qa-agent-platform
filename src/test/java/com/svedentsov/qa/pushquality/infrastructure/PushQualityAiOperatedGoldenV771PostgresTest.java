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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("push-quality-postgres")
class PushQualityAiOperatedGoldenV771PostgresTest {

    private static final String PGVECTOR_IMAGE =
        "pgvector/pgvector:pg16@sha256:"
            + "1d533553fefe4f12e5d80c7b80622ba0c382abb5758856f"
            + "52983d8789179f0fb";

    private static final PostgreSQLContainer<?> POSTGRES =
        new PostgreSQLContainer<>(
            DockerImageName.parse(PGVECTOR_IMAGE)
                .asCompatibleSubstituteFor("postgres")
        )
            .withDatabaseName("push_golden_v771_ai_authority")
            .withUsername("qa")
            .withPassword("qa");

    private static Flyway flyway;

    @BeforeAll
    static void migrate() throws Exception {
        POSTGRES.start();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
        }
        flyway = Flyway.configure()
            .dataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(),
                POSTGRES.getPassword()
            )
            .locations("classpath:db/migration")
            .outOfOrder(true)
            .validateOnMigrate(false)
            .target("771")
            .load();
        PushQualityMigrationTestSupport.migrateAllPending(flyway);
    }

    @AfterAll
    static void stopPostgres() {
        POSTGRES.stop();
    }

    @Test
    void migratesOnceAndCreatesTheAppendOnlyAuthorityGraph()
        throws Exception {
        flyway.validate();
        PushQualityMigrationTestSupport.assertRepeatIsNoOp(flyway);
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(text(statement, """
                SELECT version
                  FROM flyway_schema_history
                 WHERE success
                 ORDER BY installed_rank DESC
                 LIMIT 1
                """)).isEqualTo("771");
            assertThat(integer(statement, """
                SELECT count(*)::INTEGER
                  FROM pg_class relation
                  JOIN pg_namespace namespace
                    ON namespace.oid = relation.relnamespace
                 WHERE namespace.nspname = 'public'
                   AND relation.relname IN (
                       'push_quality_golden_ai_principal_grants',
                       'push_quality_golden_ai_execution_receipts',
                       'push_quality_golden_dataset_ai_control_evidence'
                   )
                """)).isEqualTo(3);
            assertThat(integer(statement, """
                SELECT count(*)::INTEGER
                  FROM pg_trigger trigger
                 WHERE NOT trigger.tgisinternal
                   AND trigger.tgname IN (
                       'trg_push_quality_golden_ai_grant_guard_v771',
                       'trg_push_quality_golden_ai_exec_immutable_v771',
                       'trg_push_quality_golden_ai_control_immutable_v771'
                   )
                """)).isEqualTo(3);
        }
    }

    @Test
    void keepsHumanMembershipAndAiGrantAsAnExclusiveChoice()
        throws Exception {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(text(statement, """
                SELECT is_nullable
                  FROM information_schema.columns
                 WHERE table_schema = 'public'
                   AND table_name =
                       'push_quality_golden_dataset_participants'
                   AND column_name = 'membership_id'
                """)).isEqualTo("YES");
            String constraint = text(statement, """
                SELECT pg_get_constraintdef(value.oid)
                  FROM pg_constraint value
                 WHERE value.conname =
                       'ck_push_quality_golden_ds_part_principal_v771'
                """);
            assertThat(constraint).contains(
                "principal_type", "HUMAN", "AI_AGENT",
                "membership_id IS NOT NULL",
                "ai_principal_grant_id IS NOT NULL"
            );
        }
    }

    @Test
    void exposesOnlyInvokerSafeCommandsToRuntime() throws Exception {
        try (Connection connection = POSTGRES.createConnection("");
            Statement statement = connection.createStatement()) {
            String signature =
                "push_quality_golden_record_ai_execution_v771("
                    + "uuid,uuid,uuid,text,uuid,text,uuid,text,text,text,"
                    + "text,uuid,text,text,timestamp with time zone)";
            assertThat(bool(statement, """
                SELECT NOT procedure.prosecdef
                       AND array_to_string(procedure.proconfig, ',')
                           LIKE '%%search_path=pg_catalog, public%%'
                  FROM pg_proc procedure
                 WHERE procedure.oid = to_regprocedure('%s')
                """.formatted(signature))).isTrue();
            assertThat(bool(statement, """
                SELECT has_function_privilege(
                    'qa_runtime', '%s', 'EXECUTE'
                )
                """.formatted(signature))).isTrue();
            assertThat(bool(statement, """
                SELECT has_table_privilege(
                    'qa_runtime',
                    'push_quality_golden_ai_execution_receipts',
                    'INSERT'
                ) AND NOT has_table_privilege(
                    'qa_runtime',
                    'push_quality_golden_ai_execution_receipts',
                    'UPDATE'
                ) AND NOT has_table_privilege(
                    'qa_runtime',
                    'push_quality_golden_ai_execution_receipts',
                    'DELETE'
                )
                """)).isTrue();
        }
    }

    @Test
    void encodesStrictOperationRolesAndIndependentControl() throws Exception {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            String executionCheck = text(statement, """
                SELECT pg_get_constraintdef(value.oid)
                  FROM pg_constraint value
                 WHERE value.conname =
                       'ck_push_quality_golden_ai_exec_values_v771'
                """);
            assertThat(executionCheck).contains(
                "FREEZE_REGISTRY", "MATERIALIZE_RELEASE", "CURATOR",
                "SUBMIT_VOTE", "REVIEWER_A", "REVIEWER_B",
                "ADJUDICATE", "ADJUDICATOR",
                "VERIFY_INDEPENDENT_CONTROL", "DECIDE_RELEASE",
                "QA_LEAD"
            );
            String controlValidator = text(statement, """
                SELECT pg_get_functiondef(procedure.oid)
                  FROM pg_proc procedure
                 WHERE procedure.proname =
                       'validate_push_quality_golden_ai_control_v771'
                """);
            assertThat(controlValidator).contains(
                "control_revision.contamination_status = 'CLEAN'",
                "control_dataset.purpose = 'HELD_OUT'",
                "candidate.dataset_id <> NEW.dataset_id",
                "exact_binding.run_id = run.id"
            ).doesNotContain("PRODUCTION");
        }
    }

    @Test
    void acceptsOnlyDedicatedNonInteractiveServiceGrants() throws Exception {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            statement.executeUpdate("""
                INSERT INTO iam_users (
                    id, account_type, identity_source, username,
                    normalized_username, display_name, password_hash,
                    status, interactive_login_allowed
                ) VALUES (
                    '77100000-0000-4000-8000-000000000001',
                    'HUMAN', 'LOCAL', 'v771-authority-admin',
                    'v771-authority-admin', 'V771 Authority Admin',
                    '{noop}v771', 'ACTIVE', TRUE
                )
                """);
            statement.executeUpdate("""
                INSERT INTO iam_user_roles (user_id, role_id, reason)
                SELECT '77100000-0000-4000-8000-000000000001', id,
                       'V771 authority migration test'
                  FROM iam_roles
                 WHERE code = 'ADMIN'
                """);
            statement.executeUpdate("""
                INSERT INTO test_case_projects (id, name, status, created_by)
                VALUES (
                    '77100000-0000-4000-8000-000000000002',
                    'V771 AI authority', 'ACTIVE', 'migration-test'
                )
                """);
            statement.executeUpdate("""
                INSERT INTO project_memberships (
                    project_id, user_id, granted_by, grant_reason
                ) VALUES (
                    '77100000-0000-4000-8000-000000000002',
                    '77100000-0000-4000-8000-000000000001',
                    '77100000-0000-4000-8000-000000000001',
                    'V771 authority migration test'
                )
                """);
            statement.executeUpdate("""
                INSERT INTO iam_users (
                    id, account_type, identity_source, username,
                    normalized_username, display_name, status,
                    interactive_login_allowed
                ) VALUES
                    ('77100000-0000-4000-8000-000000000011',
                     'SERVICE', 'SERVICE', 'v771-ai-curator',
                     'v771-ai-curator', 'V771 AI Curator', 'ACTIVE', FALSE),
                    ('77100000-0000-4000-8000-000000000012',
                     'SERVICE', 'SERVICE', 'v771-ai-reviewer-a',
                     'v771-ai-reviewer-a', 'V771 AI Reviewer A',
                     'ACTIVE', FALSE),
                    ('77100000-0000-4000-8000-000000000013',
                     'SERVICE', 'SERVICE', 'v771-ai-reviewer-b',
                     'v771-ai-reviewer-b', 'V771 AI Reviewer B',
                     'ACTIVE', FALSE),
                    ('77100000-0000-4000-8000-000000000014',
                     'SERVICE', 'SERVICE', 'v771-ai-adjudicator',
                     'v771-ai-adjudicator', 'V771 AI Adjudicator',
                     'ACTIVE', FALSE),
                    ('77100000-0000-4000-8000-000000000015',
                     'SERVICE', 'SERVICE', 'v771-ai-qa-lead',
                     'v771-ai-qa-lead', 'V771 AI QA Lead', 'ACTIVE', FALSE)
                """);
            statement.executeUpdate("""
                INSERT INTO push_quality_golden_ai_principal_grants (
                    id, project_id, principal_user_id, workflow_role,
                    provider, model, agent_profile_hash, instruction_hash,
                    granted_by_user_id, grant_reason, granted_at
                ) VALUES
                    ('77100000-0000-4000-8000-000000000021',
                     '77100000-0000-4000-8000-000000000002',
                     '77100000-0000-4000-8000-000000000011', 'CURATOR',
                     'local', 'model-v1', repeat('a', 64), repeat('b', 64),
                     '77100000-0000-4000-8000-000000000001',
                     'Dedicated AI curator grant', now()),
                    ('77100000-0000-4000-8000-000000000022',
                     '77100000-0000-4000-8000-000000000002',
                     '77100000-0000-4000-8000-000000000012', 'REVIEWER_A',
                     'local', 'model-v1', repeat('c', 64), repeat('d', 64),
                     '77100000-0000-4000-8000-000000000001',
                     'Dedicated AI reviewer A grant', now()),
                    ('77100000-0000-4000-8000-000000000023',
                     '77100000-0000-4000-8000-000000000002',
                     '77100000-0000-4000-8000-000000000013', 'REVIEWER_B',
                     'local', 'model-v1', repeat('e', 64), repeat('f', 64),
                     '77100000-0000-4000-8000-000000000001',
                     'Dedicated AI reviewer B grant', now()),
                    ('77100000-0000-4000-8000-000000000024',
                     '77100000-0000-4000-8000-000000000002',
                     '77100000-0000-4000-8000-000000000014', 'ADJUDICATOR',
                     'local', 'model-v1', repeat('1', 64), repeat('2', 64),
                     '77100000-0000-4000-8000-000000000001',
                     'Dedicated AI adjudicator grant', now()),
                    ('77100000-0000-4000-8000-000000000025',
                     '77100000-0000-4000-8000-000000000002',
                     '77100000-0000-4000-8000-000000000015', 'QA_LEAD',
                     'local', 'model-v1', repeat('3', 64), repeat('4', 64),
                     '77100000-0000-4000-8000-000000000001',
                     'Dedicated AI QA lead grant', now())
                """);
            assertThat(integer(statement, """
                SELECT count(*)::INTEGER
                  FROM push_quality_golden_ai_principal_grants
                 WHERE project_id =
                       '77100000-0000-4000-8000-000000000002'
                   AND revoked_at IS NULL
                """)).isEqualTo(5);
            assertThat(integer(statement, """
                SELECT count(*)::INTEGER
                  FROM iam_users principal
             LEFT JOIN project_memberships membership
                    ON membership.user_id = principal.id
             LEFT JOIN iam_user_roles role_grant
                    ON role_grant.user_id = principal.id
             LEFT JOIN iam_user_permissions permission_grant
                    ON permission_grant.user_id = principal.id
                 WHERE principal.id BETWEEN
                       '77100000-0000-4000-8000-000000000011'::UUID
                       AND '77100000-0000-4000-8000-000000000015'::UUID
                   AND (membership.user_id IS NOT NULL
                        OR role_grant.user_id IS NOT NULL
                        OR permission_grant.user_id IS NOT NULL)
                """)).isZero();
            connection.commit();
        }

        assertThatThrownBy(() -> {
            try (Connection connection = POSTGRES.createConnection("");
                 Statement statement = connection.createStatement()) {
                statement.executeUpdate("""
                    INSERT INTO push_quality_golden_ai_principal_grants (
                        id, project_id, principal_user_id, workflow_role,
                        provider, model, agent_profile_hash,
                        instruction_hash, granted_by_user_id,
                        grant_reason, granted_at
                    ) VALUES (
                        '77100000-0000-4000-8000-000000000099',
                        '77100000-0000-4000-8000-000000000002',
                        '77100000-0000-4000-8000-000000000001',
                        'CURATOR', 'local', 'model-v1', repeat('5', 64),
                        repeat('6', 64),
                        '77100000-0000-4000-8000-000000000001',
                        'Human principal must be rejected', now()
                    )
                    """);
            }
        }).isInstanceOf(SQLException.class)
            .hasMessageContaining("non-interactive SERVICE identity");

        assertThatThrownBy(() -> {
            try (Connection connection = POSTGRES.createConnection("");
                 Statement statement = connection.createStatement()) {
                statement.executeUpdate("""
                    INSERT INTO iam_user_roles (user_id, role_id, reason)
                    SELECT '77100000-0000-4000-8000-000000000011', id,
                           'Forbidden human role on AI principal'
                      FROM iam_roles
                     WHERE code = 'USER'
                    """);
            }
        }).isInstanceOf(SQLException.class);

        assertThatThrownBy(() -> {
            try (Connection connection = POSTGRES.createConnection("");
                 Statement statement = connection.createStatement()) {
                statement.executeUpdate("""
                    UPDATE iam_users
                       SET account_type = 'HUMAN',
                           identity_source = 'EXTERNAL',
                           interactive_login_allowed = TRUE
                     WHERE id =
                           '77100000-0000-4000-8000-000000000011'
                    """);
            }
        }).isInstanceOf(SQLException.class)
            .hasMessageContaining("must remain an active non-interactive");
    }

    private static int integer(Statement statement, String sql)
        throws SQLException {
        try (ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getInt(1);
        }
    }

    private static String text(Statement statement, String sql)
        throws SQLException {
        try (ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getString(1);
        }
    }

    private static boolean bool(Statement statement, String sql)
        throws SQLException {
        try (ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getBoolean(1);
        }
    }
}
