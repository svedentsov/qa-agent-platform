package com.svedentsov.qa.pushquality.infrastructure;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-postgres")
class PushQualitySchemaEquivalencePostgresTest {

    private static final String PGVECTOR_IMAGE =
            "pgvector/pgvector:pg16@sha256:"
                    + "1d533553fefe4f12e5d80c7b80622ba0c382abb5758856f"
                    + "52983d8789179f0fb";
    private static final String FRESH_DATABASE = "push_quality_fresh";
    private static final String UPGRADED_DATABASE = "push_quality_upgraded";
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>(
                    DockerImageName.parse(PGVECTOR_IMAGE)
                            .asCompatibleSubstituteFor("postgres")
            )
                    .withDatabaseName("push_quality_migration_topology")
                    .withUsername("qa")
                    .withPassword("qa");

    private static List<String> freshSchema;
    private static List<String> upgradedSchema;
    private static List<String> freshRuntimePrivileges;
    private static List<String> upgradedRuntimePrivileges;
    private static int freshMigrationCount;
    private static int upgradedMigrationCount;
    private static Integer freshV490Checksum;
    private static Integer upgradedV490Checksum;

    @BeforeAll
    static void migrateFreshAndExistingPlatform() throws SQLException {
        POSTGRES.start();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
            statement.execute("CREATE ROLE qa_audit_query NOLOGIN");
            statement.execute("CREATE ROLE qa_audit_retention NOLOGIN");
            statement.execute("CREATE ROLE qa_audit_retention_operator NOLOGIN");
            statement.execute("CREATE DATABASE " + FRESH_DATABASE);
            statement.execute("CREATE DATABASE " + UPGRADED_DATABASE);
        }

        Flyway fresh = flyway(FRESH_DATABASE, null);
        freshMigrationCount =
                PushQualityMigrationTestSupport.migrateAllPending(fresh);
        fresh.validate();
        PushQualityMigrationTestSupport.assertRepeatIsNoOp(fresh);

        // The platform no longer supports the partial V466 module-installation
        // compatibility path. Exercise an actual complete platform at the
        // pre-native-inference revision, then apply all new migrations.
        Flyway previousPlatform = flyway(UPGRADED_DATABASE, "829");
        PushQualityMigrationTestSupport.migrateAllPending(previousPlatform);
        previousPlatform.validate();
        Flyway upgraded = flyway(UPGRADED_DATABASE, null);
        upgradedMigrationCount =
                PushQualityMigrationTestSupport.migrateAllPending(upgraded);
        upgraded.validate();
        PushQualityMigrationTestSupport.assertRepeatIsNoOp(upgraded);

        freshSchema = schemaSignature(FRESH_DATABASE);
        upgradedSchema = schemaSignature(UPGRADED_DATABASE);
        freshRuntimePrivileges = runtimePrivileges(FRESH_DATABASE);
        upgradedRuntimePrivileges = runtimePrivileges(UPGRADED_DATABASE);
        freshV490Checksum = migrationChecksum(FRESH_DATABASE, "490");
        upgradedV490Checksum = migrationChecksum(UPGRADED_DATABASE, "490");
    }

    @AfterAll
    static void stopPostgres() {
        POSTGRES.stop();
    }

    @Test
    void runtimeCannotReadOrMutateRetiredOperatorStorageAfterFreshOrUpgrade() throws Exception {
        for (String database : List.of(FRESH_DATABASE, UPGRADED_DATABASE)) {
            String url = POSTGRES.getJdbcUrl().replace("/" + POSTGRES.getDatabaseName(), "/" + database);
            try (var connection = DriverManager.getConnection(url, POSTGRES.getUsername(), POSTGRES.getPassword());
                 var statement = connection.createStatement();
                 var rows = statement.executeQuery("""
                     SELECT bool_and(to_regclass(relation) IS NULL)
                     FROM unnest(ARRAY['public.push_quality_golden_operator_artifact_versions',
                         'public.push_quality_golden_operator_artifact_heads']) relation
                     """)) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getBoolean(1)).as(database + " removes the obsolete operator store").isTrue();
            }
        }
    }

    @Test
    void freshAndUpgradedPlatformProduceEquivalentPushSchema() {
        assertThat(freshMigrationCount).isPositive();
        assertThat(upgradedMigrationCount).isPositive();
        assertThat(freshSchema)
                .as("fresh platform and V829-to-head platform schemas")
                .isNotEmpty()
                .containsExactlyElementsOf(upgradedSchema);
        assertFunctionSignature(
                freshSchema, "guard_push_evaluator_quality_slot_update"
        );
        assertFunctionSignature(
                freshSchema, "validate_push_evaluator_quality_ready"
        );
        assertFunctionSignature(
                freshSchema,
                "reserve_push_evaluator_quality_shared_call_v753",
                "p_project_id uuid, p_run_id uuid, p_semantic_batch_id uuid, "
                        + "p_attempt_id uuid, p_evaluator_codes text[]"
        );
        assertFunctionSignature(
                freshSchema,
                "record_push_evaluator_quality_shared_call_v753",
                "p_project_id uuid, p_run_id uuid, p_semantic_batch_id uuid, "
                        + "p_attempt_id uuid, p_evaluator_codes text[], "
                        + "p_currency character"
        );
    }

    @Test
    void bothPathsApplyTheSamePublishedV490Checksum() {
        assertThat(freshV490Checksum).isNotNull();
        assertThat(upgradedV490Checksum).isEqualTo(freshV490Checksum);
    }

    @Test
    void productionStartupPrivilegeProbePassesAfterRepeatedReconciliation() throws SQLException {
        for (String database:List.of(FRESH_DATABASE,UPGRADED_DATABASE)) {
            try (Connection connection=connection(database); Statement statement=connection.createStatement()) {
                statement.execute("SELECT public.reconcile_application_security_definer_privileges()");
                statement.execute("SET ROLE qa_runtime");
                var violations=new ArrayList<String>();
                try (ResultSet result=statement.executeQuery(com.svedentsov.qa.audit.config.PostgresAuditDatabasePrivilegeProbe.VALIDATION_SQL)) {
                    while (result.next()) violations.add(result.getString(1));
                }
                assertThat(violations).as("production startup privilege gate on %s",database).isEmpty();
            }
        }
    }

    @Test
    void freshAndUpgradedPlatformProduceEquivalentRuntimeAcl() {
        assertThat(freshRuntimePrivileges)
                .as("qa_runtime Push table privileges")
                .containsExactlyElementsOf(upgradedRuntimePrivileges);
        assertDeniedRuntimeFunction(
                freshRuntimePrivileges,
                "guard_push_evaluator_quality_slot_update"
        );
        assertDeniedRuntimeFunction(
                freshRuntimePrivileges,
                "validate_push_evaluator_quality_ready"
        );
        assertAllowedRuntimeFunction(
                freshRuntimePrivileges,
                "reserve_push_evaluator_quality_shared_call_v753",
                "p_project_id uuid, p_run_id uuid, p_semantic_batch_id uuid, "
                        + "p_attempt_id uuid, p_evaluator_codes text[]"
        );
        assertAllowedRuntimeFunction(
                freshRuntimePrivileges,
                "record_push_evaluator_quality_shared_call_v753",
                "p_project_id uuid, p_run_id uuid, p_semantic_batch_id uuid, "
                        + "p_attempt_id uuid, p_evaluator_codes text[], "
                        + "p_currency character"
        );
    }

    private static void assertFunctionSignature(
            List<String> signatures,
            String functionName
    ) {
        assertThat(signatures.stream().anyMatch(signature ->
                signature.startsWith("function|" + functionName + "|")
        ))
                .as("schema signature for %s", functionName)
                .isTrue();
    }

    private static void assertFunctionSignature(
            List<String> signatures,
            String functionName,
            String identityArguments
    ) {
        assertThat(signatures.stream().anyMatch(signature ->
                signature.startsWith(
                        "function|" + functionName + "|" + identityArguments + "|"
                )
        ))
                .as("exact schema signature for %s", functionName)
                .isTrue();
    }

    private static void assertDeniedRuntimeFunction(
            List<String> signatures,
            String functionName
    ) {
        assertThat(signatures.stream().anyMatch(signature ->
                signature.startsWith(
                        "routine-effective|" + functionName + "|"
                ) && (
                        signature.endsWith("|false")
                                || signature.endsWith("|f")
                )
        ))
                .as("qa_runtime must not execute trigger function %s", functionName)
                .isTrue();
    }

    private static void assertAllowedRuntimeFunction(
            List<String> signatures,
            String functionName,
            String identityArguments
    ) {
        assertThat(signatures)
                .as("explicit qa_runtime grant for %s", functionName)
                .contains("routine|" + functionName + "|EXECUTE|NO");
        assertThat(signatures.stream().anyMatch(signature ->
                signature.equals(
                        "routine-effective|" + functionName + "|"
                                + identityArguments + "|true"
                ) || signature.equals(
                        "routine-effective|" + functionName + "|"
                                + identityArguments + "|t"
                )
        ))
                .as("qa_runtime must execute %s with its exact signature", functionName)
                .isTrue();
    }

    private static Flyway flyway(String database, String targetVersion) {
        var configuration = Flyway.configure()
                .dataSource(
                        jdbcUrl(database),
                        POSTGRES.getUsername(),
                        POSTGRES.getPassword()
                )
                .locations("classpath:db/migration")
                .outOfOrder(true)
                .validateOnMigrate(false);
        if (targetVersion != null) {
            configuration.target(targetVersion);
        }
        return configuration.load();
    }

    private static List<String> schemaSignature(String database)
            throws SQLException {
        List<String> signature = new ArrayList<>();
        try (Connection connection = connection(database);
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("""
                     SELECT signature
                       FROM (
                         SELECT concat_ws('|',
                                    'relation', c.relname, c.relkind::text)
                                    AS signature
                           FROM pg_class c
                           JOIN pg_namespace n ON n.oid = c.relnamespace
                          WHERE n.nspname = 'public'
                            AND (
                                c.relname LIKE 'push\\_%' ESCAPE '\\'
                                OR c.relname = 'project_memberships'
                            )
                            AND c.relkind IN ('r', 'p', 'v', 'm', 'S')
                         UNION ALL
                         SELECT concat_ws('|',
                                    'column', table_name,
                                    lpad(ordinal_position::text, 4, '0'),
                                    column_name, data_type, udt_name,
                                    is_nullable, coalesce(column_default, ''))
                           FROM information_schema.columns
                          WHERE table_schema = 'public'
                            AND (
                                table_name LIKE 'push\\_%' ESCAPE '\\'
                                OR table_name = 'project_memberships'
                            )
                         UNION ALL
                         SELECT concat_ws('|',
                                    'constraint', relation.relname,
                                    constraint_row.conname,
                                    constraint_row.contype::text,
                                    pg_get_constraintdef(
                                        constraint_row.oid, true
                                    ))
                           FROM pg_constraint constraint_row
                           JOIN pg_class relation
                             ON relation.oid = constraint_row.conrelid
                           JOIN pg_namespace namespace
                             ON namespace.oid = relation.relnamespace
                          WHERE namespace.nspname = 'public'
                            AND (
                                relation.relname LIKE 'push\\_%' ESCAPE '\\'
                                OR relation.relname = 'project_memberships'
                            )
                         UNION ALL
                         SELECT concat_ws('|',
                                    'index', tablename, indexname, indexdef)
                           FROM pg_indexes
                          WHERE schemaname = 'public'
                            AND (
                                tablename LIKE 'push\\_%' ESCAPE '\\'
                                OR tablename = 'project_memberships'
                            )
                         UNION ALL
                         SELECT concat_ws('|',
                                    'trigger', relation.relname,
                                    trigger_row.tgname,
                                    pg_get_triggerdef(trigger_row.oid, true))
                           FROM pg_trigger trigger_row
                           JOIN pg_class relation
                             ON relation.oid = trigger_row.tgrelid
                           JOIN pg_namespace namespace
                             ON namespace.oid = relation.relnamespace
                          WHERE namespace.nspname = 'public'
                            AND (
                                relation.relname LIKE 'push\\_%' ESCAPE '\\'
                                OR relation.relname = 'project_memberships'
                                OR (
                                    relation.relname =
                                        'iam_security_audit_events'
                                    AND trigger_row.tgname =
                                        'trg_audit_expect_iam_security_event'
                                )
                            )
                            AND NOT trigger_row.tgisinternal
                         UNION ALL
                         SELECT concat_ws('|',
                                    'function', procedure_row.proname,
                                    pg_get_function_identity_arguments(
                                        procedure_row.oid
                                    ),
                                    pg_get_functiondef(procedure_row.oid))
                           FROM pg_proc procedure_row
                           JOIN pg_namespace namespace
                             ON namespace.oid = procedure_row.pronamespace
                          WHERE namespace.nspname = 'public'
                            AND procedure_row.proname IN (
                                'validate_project_membership_target',
                                'guard_project_membership_update',
                                'reject_project_membership_delete',
                                'iam_bump_project_membership_security_version',
                                'audit_expect_iam_security_event',
                                'audit_register_source_expectation',
                                'reconcile_application_security_definer_privileges_v527',
                                'reconcile_application_security_definer_privileges',
                                'validate_push_evaluator_quality_annotation_pilot_insert',
                                'validate_push_evaluator_quality_annotation_pilot_slot_insert',
                                'guard_push_evaluator_quality_annotation_pilot_update',
                                'guard_push_evaluator_quality_annotation_pilot_slot_update',
                                'guard_push_quality_annotation_pilot_retention_update',
                                'guard_push_quality_annotation_batch_pilot_binding',
                                'guard_push_evaluator_quality_rate_card_interval',
                                'guard_push_evaluator_quality_rate_card_mutation',
                                'rotate_push_evaluator_quality_rate_card',
                                'validate_push_semantic_attempt_evaluator_identity_v753',
                                'validate_push_evaluator_quality_attempt_member',
                                 'check_push_evaluator_quality_attempt_members',
                                 'reserve_push_evaluator_quality_configurable_member',
                                 'reserve_push_evaluator_quality_shared_call_v753',
                                 'validate_push_semantic_exchange_membership_v753',
                                 'validate_push_evaluator_quality_attempt_attribution',
                                 'check_push_evaluator_quality_attempt_attributions',
                                 'record_push_evaluator_quality_shared_call_v753',
                                'push_evaluator_quality_comparison_release_eligible',
                                'guard_push_evaluator_quality_policy_task_type',
                                'guard_push_quality_revision_contamination_state',
                                'validate_push_evaluator_quality_contamination_event',
                                'reject_push_evaluator_quality_contamination_event_mutation',
                                 'validate_push_evaluator_quality_decision',
                                 'validate_push_evaluator_quality_slot_insert',
                                 'guard_push_evaluator_quality_slot_update',
                                 'validate_push_evaluator_quality_ready',
                                 'guard_push_quality_annotation_batch_update',
                                'check_push_evaluator_quality_revoke_atomicity'
                            )
                         UNION ALL
                         SELECT concat_ws('|',
                                    'membership-audit-contract',
                                    position(
                                        'access.project.membership_granted'
                                        IN pg_get_expr(
                                            contract.conbin,
                                            contract.conrelid
                                        )
                                    ) > 0,
                                    position(
                                        'access.project.membership_revoked'
                                        IN pg_get_expr(
                                            contract.conbin,
                                            contract.conrelid
                                        )
                                    ) > 0)
                           FROM pg_constraint contract
                          WHERE contract.conrelid =
                                    'public.audit_source_expectations'::regclass
                            AND contract.conname =
                                    'ck_audit_source_expectation_contract'
                       ) schema_objects
                      ORDER BY signature
                     """)) {
            while (rows.next()) {
                signature.add(normalize(rows.getString(1)));
            }
        }
        return List.copyOf(signature);
    }

    private static List<String> runtimePrivileges(String database)
            throws SQLException {
        List<String> privileges = new ArrayList<>();
        try (Connection connection = connection(database);
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("""
                     SELECT signature
                       FROM (
                         SELECT concat_ws('|',
                                    'table', table_name,
                                    privilege_type, is_grantable) AS signature
                           FROM information_schema.role_table_grants
                          WHERE table_schema = 'public'
                            AND (
                                table_name LIKE 'push\\_%' ESCAPE '\\'
                                OR table_name = 'project_memberships'
                            )
                            AND grantee = 'qa_runtime'
                         UNION ALL
                         SELECT concat_ws('|',
                                    'column', table_name, column_name,
                                    privilege_type, is_grantable) AS signature
                           FROM information_schema.column_privileges
                          WHERE table_schema = 'public'
                            AND (
                                table_name LIKE 'push\\_%' ESCAPE '\\'
                                OR table_name = 'project_memberships'
                            )
                            AND grantee = 'qa_runtime'
                         UNION ALL
                         SELECT concat_ws('|',
                                    'routine', routine_name,
                                    privilege_type, is_grantable) AS signature
                           FROM information_schema.role_routine_grants
                          WHERE routine_schema = 'public'
                            AND grantee = 'qa_runtime'
                            AND routine_name IN (
                                'validate_project_membership_target',
                                'guard_project_membership_update',
                                'reject_project_membership_delete',
                                'iam_bump_project_membership_security_version',
                                'audit_expect_iam_security_event',
                                'audit_register_source_expectation',
                                'validate_push_evaluator_quality_annotation_pilot_insert',
                                'validate_push_evaluator_quality_annotation_pilot_slot_insert',
                                'guard_push_evaluator_quality_annotation_pilot_update',
                                'guard_push_evaluator_quality_annotation_pilot_slot_update',
                                'guard_push_quality_annotation_pilot_retention_update',
                                'guard_push_quality_annotation_batch_pilot_binding',
                                'guard_push_evaluator_quality_rate_card_interval',
                                'guard_push_evaluator_quality_rate_card_mutation',
                                'rotate_push_evaluator_quality_rate_card',
                                'validate_push_semantic_attempt_evaluator_identity_v753',
                                'validate_push_evaluator_quality_attempt_member',
                                 'check_push_evaluator_quality_attempt_members',
                                 'reserve_push_evaluator_quality_configurable_member',
                                 'reserve_push_evaluator_quality_shared_call_v753',
                                 'validate_push_semantic_exchange_membership_v753',
                                 'validate_push_evaluator_quality_attempt_attribution',
                                 'check_push_evaluator_quality_attempt_attributions',
                                 'record_push_evaluator_quality_shared_call_v753',
                                'push_evaluator_quality_comparison_release_eligible',
                                'guard_push_evaluator_quality_policy_task_type',
                                'guard_push_quality_revision_contamination_state',
                                'validate_push_evaluator_quality_contamination_event',
                                'reject_push_evaluator_quality_contamination_event_mutation',
                                 'validate_push_evaluator_quality_decision',
                                 'validate_push_evaluator_quality_slot_insert',
                                 'guard_push_evaluator_quality_slot_update',
                                 'validate_push_evaluator_quality_ready',
                                 'guard_push_quality_annotation_batch_update',
                                'check_push_evaluator_quality_revoke_atomicity'
                            )
                         UNION ALL
                         SELECT concat_ws('|',
                                    'routine-effective',
                                    procedure_row.proname,
                                    pg_get_function_identity_arguments(
                                        procedure_row.oid
                                    ),
                                    has_function_privilege(
                                        'qa_runtime', procedure_row.oid,
                                        'EXECUTE'
                                    )) AS signature
                           FROM pg_proc procedure_row
                           JOIN pg_namespace namespace
                             ON namespace.oid = procedure_row.pronamespace
                          WHERE namespace.nspname = 'public'
                            AND procedure_row.proname IN (
                                'validate_project_membership_target',
                                'guard_project_membership_update',
                                'reject_project_membership_delete',
                                'iam_bump_project_membership_security_version',
                                'audit_expect_iam_security_event',
                                'audit_register_source_expectation',
                                'validate_push_evaluator_quality_annotation_pilot_insert',
                                'validate_push_evaluator_quality_annotation_pilot_slot_insert',
                                'guard_push_evaluator_quality_annotation_pilot_update',
                                'guard_push_evaluator_quality_annotation_pilot_slot_update',
                                'guard_push_quality_annotation_pilot_retention_update',
                                'guard_push_quality_annotation_batch_pilot_binding',
                                'guard_push_evaluator_quality_rate_card_interval',
                                'guard_push_evaluator_quality_rate_card_mutation',
                                'rotate_push_evaluator_quality_rate_card',
                                'validate_push_semantic_attempt_evaluator_identity_v753',
                                'validate_push_evaluator_quality_attempt_member',
                                 'check_push_evaluator_quality_attempt_members',
                                 'reserve_push_evaluator_quality_configurable_member',
                                 'reserve_push_evaluator_quality_shared_call_v753',
                                 'validate_push_semantic_exchange_membership_v753',
                                 'validate_push_evaluator_quality_attempt_attribution',
                                 'check_push_evaluator_quality_attempt_attributions',
                                 'record_push_evaluator_quality_shared_call_v753',
                                'push_evaluator_quality_comparison_release_eligible',
                                'guard_push_evaluator_quality_policy_task_type',
                                'guard_push_quality_revision_contamination_state',
                                'validate_push_evaluator_quality_contamination_event',
                                'reject_push_evaluator_quality_contamination_event_mutation',
                                 'validate_push_evaluator_quality_decision',
                                 'validate_push_evaluator_quality_slot_insert',
                                 'guard_push_evaluator_quality_slot_update',
                                 'validate_push_evaluator_quality_ready',
                                 'guard_push_quality_annotation_batch_update',
                                'check_push_evaluator_quality_revoke_atomicity'
                            )
                       ) runtime_acl
                      ORDER BY signature
                     """)) {
            while (rows.next()) {
                privileges.add(rows.getString(1));
            }
        }
        return List.copyOf(privileges);
    }

    private static Integer migrationChecksum(String database, String version)
            throws SQLException {
        try (Connection connection = connection(database);
             var statement = connection.prepareStatement("""
                     SELECT checksum
                       FROM flyway_schema_history
                      WHERE version = ?
                        AND success
                     """)) {
            statement.setString(1, version);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getObject(1, Integer.class);
            }
        }
    }

    private static Connection connection(String database)
            throws SQLException {
        return DriverManager.getConnection(
                jdbcUrl(database),
                POSTGRES.getUsername(),
                POSTGRES.getPassword()
        );
    }

    private static String jdbcUrl(String database) {
        return "jdbc:postgresql://" + POSTGRES.getHost() + ":"
                + POSTGRES.getMappedPort(5432) + "/" + database;
    }

    private static String normalize(String value) {
        return value.replaceAll("\\s+", " ")
                .trim()
                // V874 derives FK/index/trigger names from the PostgreSQL
                // relation OID.  OIDs legitimately differ between a fresh
                // database and one upgraded through an earlier history;
                // the relation name and the constraint/index definition
                // above remain the stable schema contract.
                .replaceAll(
                        "((?:fk|ix|trg)_project_reference_v874_)\\d+",
                        "$1<relation_oid>"
                );
    }
}
