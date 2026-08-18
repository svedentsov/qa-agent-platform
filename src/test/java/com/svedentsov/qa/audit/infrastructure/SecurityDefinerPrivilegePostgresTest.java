package com.svedentsov.qa.audit.infrastructure;

import com.svedentsov.qa.audit.config.AuditDatabasePrivilegeAssessment;
import com.svedentsov.qa.audit.config.PostgresAuditDatabasePrivilegeProbe;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactoryOptions;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import org.springframework.r2dbc.core.DatabaseClient;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.List;

import static com.svedentsov.qa.pushquality.infrastructure.PushQualityMigrationTestSupport.migrateAllPending;
import static io.r2dbc.spi.ConnectionFactoryOptions.PASSWORD;
import static io.r2dbc.spi.ConnectionFactoryOptions.USER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Real PostgreSQL proof for the V430 repair and the current chained allowlist. */
class SecurityDefinerPrivilegePostgresTest {

    private static final String RUNTIME_PASSWORD = "runtime-v430-test";

    private static final DockerImageName PGVECTOR_IMAGE = DockerImageName
            .parse("pgvector/pgvector:pg16")
            .asCompatibleSubstituteFor("postgres");

    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(PGVECTOR_IMAGE)
            .withDatabaseName("qa_security_definer_v430")
            .withUsername("qa")
            .withPassword("qa");

    private static final String RATE_CARD_ROTATION_SIGNATURE =
            "public.rotate_push_evaluator_quality_rate_card(uuid,character varying,"
                    + "character varying,character,numeric,numeric,numeric,numeric,"
                    + "timestamp with time zone,character,character varying,"
                    + "timestamp with time zone)";

    private static final List<String> RUNTIME_ALLOWLIST = List.of(
            "public.reserve_workspace_defect_journey_command(uuid,uuid,uuid,character varying,character varying,uuid,character,bigint,character,character varying,character,timestamp with time zone)",
            "public.complete_workspace_defect_journey_command(uuid,uuid,character)",
            "public.append_workspace_regression_ci_receipt(uuid,uuid,uuid,character varying,character varying,character varying,character varying,character varying,integer,character,character,character varying,character varying,character,character,character,character,character,character,character varying,integer,character,character varying,timestamp with time zone,timestamp with time zone,timestamp with time zone,character,character,text)",
            "public.create_local_j3_platform_defect(uuid,character varying,character,uuid,character varying,uuid,uuid,character,character varying,character,character,character,character varying,character varying,text,text,timestamp with time zone)",
            "public.append_j4_local_browser_receipt(character varying,uuid,uuid,uuid,uuid,uuid,character varying,character,text,character,text,character,timestamp with time zone)",
            "public.purge_agent_j6_local_dataset(uuid,character varying,character,timestamp with time zone)",
            "public.prepare_agent_chat_issue_defect_preview(uuid,uuid,uuid,uuid,uuid,uuid,character varying,text,text,jsonb,text,text,timestamp with time zone,timestamp with time zone)",
            "public.confirm_agent_chat_issue_defect_preview(uuid,uuid,uuid,uuid,timestamp with time zone)",
            "public.resolve_push_content_revision_retention(uuid,uuid)",
            "public.purge_push_semantic_clustering_source_data(uuid,uuid,uuid,character varying,uuid)",
            "public.reserve_push_semantic_budget_attempt(uuid,uuid,uuid,uuid,uuid,uuid,character varying,integer,integer)",
            "public.reserve_push_semantic_budget_attempt_schema_aware(uuid,uuid,uuid,uuid,uuid,uuid,character varying,integer,integer)",
            "public.record_push_semantic_budget_usage(uuid,integer,integer)",
            "public.stage_push_evaluation_batch(uuid,uuid,uuid,character varying,uuid,integer,integer,integer,character varying,jsonb)",
            "public.promote_push_evaluation_batch(uuid)",
            RATE_CARD_ROTATION_SIGNATURE,
            "public.reserve_push_evaluator_quality_shared_call_v753(uuid,uuid,uuid,uuid,text[])",
            "public.record_push_evaluator_quality_shared_call_v753(uuid,uuid,uuid,uuid,text[],character)"
    );

    private static final List<String> RETENTION_ALLOWLIST = List.of(
            "public.audit_retention_prepare_manifest(text,integer,text,interval)",
            "public.audit_retention_apply_manifest(uuid,text,integer,text)"
    );

    private static boolean runtimeCouldExecuteExpectationBeforeV430;
    private static int v430MigrationsExecuted;
    private static int throughHeadMigrationsExecuted;

    @BeforeAll
    static void migrateCleanHistoryThroughV429ThenUpgradeThroughHead()
            throws SQLException {
        POSTGRES.start();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime LOGIN PASSWORD '" + RUNTIME_PASSWORD + "'");
            statement.execute("CREATE ROLE qa_audit_query NOLOGIN");
            statement.execute("CREATE ROLE qa_audit_retention NOLOGIN");
            statement.execute("""
                    CREATE ROLE qa_audit_retention_operator
                    LOGIN PASSWORD 'retention-v430-test'
                    """);
        }

        Flyway throughV429 = Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .target(MigrationVersion.fromVersion("429"))
                .load();
        assertThat(throughV429.migrate().success).isTrue();

        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            runtimeCouldExecuteExpectationBeforeV430 = bool(statement, """
                    SELECT has_function_privilege(
                        'qa_runtime',
                        'public.audit_register_source_expectation(character varying,character varying,timestamp with time zone,character varying,character varying,character varying,bigint)'::regprocedure,
                        'EXECUTE'
                    )
                    """);
        }

        Flyway throughV430 = Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .target(MigrationVersion.fromVersion("430"))
                .load();
        v430MigrationsExecuted = throughV430.migrate().migrationsExecuted;

        Flyway throughHead = Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .load();
        throughHeadMigrationsExecuted = migrateAllPending(throughHead);
        throughHead.validate();
        assertThat(throughHead.migrate().migrationsExecuted).isZero();
    }

    @AfterAll
    static void stopPostgres() {
        POSTGRES.stop();
    }

    @Test
    void upgradeFromV429AppliesOneForwardMigrationAndRemovesBroadRuntimeExecute()
            throws SQLException {
        assertThat(runtimeCouldExecuteExpectationBeforeV430)
                .as("V413 broad default EXECUTE is observable before the forward repair")
                .isTrue();
        assertThat(v430MigrationsExecuted).isOne();

        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(scalar(statement, """
                    SELECT count(*) FROM flyway_schema_history
                     WHERE version = '430' AND success
                    """)).isOne();
            assertThat(bool(statement, """
                    SELECT has_function_privilege(
                        'qa_runtime',
                        'public.audit_register_source_expectation(character varying,character varying,timestamp with time zone,character varying,character varying,character varying,bigint)'::regprocedure,
                        'EXECUTE'
                    )
                    """)).isFalse();
        }
    }

    @Test
    void upgradeThroughHeadInstallsCurrentSecurityDefinerContract()
            throws SQLException {
        assertThat(throughHeadMigrationsExecuted).isPositive();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(text(statement, """
                    SELECT version FROM flyway_schema_history
                     WHERE success ORDER BY installed_rank DESC LIMIT 1
                    """)).isEqualTo("754");
        }
    }

    @Test
    void cleanHistoryHasExactEffectiveSecurityDefinerAllowlists() throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(existingSignatures(statement, RUNTIME_ALLOWLIST)).isEqualTo(18);
            assertThat(existingSignatures(statement, RETENTION_ALLOWLIST)).isEqualTo(2);

            assertThat(executableSecurityDefiners(statement, "qa_runtime")).isEqualTo(18);
            assertThat(executableSecurityDefiners(statement, "qa_audit_retention_operator"))
                    .isEqualTo(2);
            assertThat(executableSecurityDefiners(statement, "qa_audit_query")).isZero();
            assertThat(executableSecurityDefiners(statement, "qa_audit_retention")).isZero();
            assertThat(publicExecutableSecurityDefiners(statement)).isZero();

            for (String signature : RUNTIME_ALLOWLIST) {
                assertThat(canExecute(statement, "qa_runtime", signature))
                        .as("runtime exact allowlist member %s", signature)
                        .isTrue();
                assertThat(canExecute(statement, "qa_audit_retention_operator", signature))
                        .as("retention operator cannot inherit runtime member %s", signature)
                        .isFalse();
            }
            for (String signature : RETENTION_ALLOWLIST) {
                assertThat(canExecute(statement, "qa_audit_retention_operator", signature))
                        .as("retention exact allowlist member %s", signature)
                        .isTrue();
                assertThat(canExecute(statement, "qa_runtime", signature))
                        .as("runtime cannot inherit retention member %s", signature)
                        .isFalse();
            }

            assertThat(forbiddenDefaultExecuteGrants(statement)).isZero();
            assertThat(canExecute(
                    statement,
                    "qa_runtime",
                    "public.reconcile_application_security_definer_privileges()"
            )).isFalse();
        }
    }

    @Test
    void runtimeCannotInvokeAuditExpectationSecurityDefiner() throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("SET ROLE qa_runtime");
            try {
                assertThatThrownBy(() -> statement.executeQuery("""
                        SELECT audit_register_source_expectation(
                            'forbidden-runtime',
                            'system.scheduler.job_started',
                            clock_timestamp(),
                            'schedule',
                            'scheduled_job',
                            'forbidden-runtime-record',
                            0
                        )
                        """))
                        .isInstanceOf(SQLException.class)
                        .extracting(error -> ((SQLException) error).getSQLState())
                        .isEqualTo("42501");
            } finally {
                statement.execute("RESET ROLE");
            }
            assertThat(scalar(statement, """
                    SELECT count(*) FROM audit_source_expectations
                     WHERE producer_id = 'forbidden-runtime'
                    """)).isZero();
        }
    }

    @Test
    void readOnlyProductionProbeDetectsPrivilegeDriftAndRecovery() throws SQLException {
        PostgresAuditDatabasePrivilegeProbe probe = new PostgresAuditDatabasePrivilegeProbe(
                runtimeDatabaseClient()
        );
        Duration timeout = Duration.ofSeconds(10);
        AuditDatabasePrivilegeAssessment before = probe.assess().block(timeout);
        assertThat(before).isNotNull();
        assertThat(before.violations()).isEmpty();

        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("""
                    GRANT EXECUTE ON FUNCTION audit_register_source_expectation(
                        VARCHAR, VARCHAR, TIMESTAMPTZ, VARCHAR, VARCHAR, VARCHAR, BIGINT
                    ) TO qa_runtime
                    """);
        }

        try {
            AuditDatabasePrivilegeAssessment drifted = probe.assess().block(timeout);
            assertThat(drifted).isNotNull();
            assertThat(drifted.violations())
                    .contains("EFFECTIVE_EXECUTE_MISMATCH:qa_runtime");
        } finally {
            try (Connection connection = POSTGRES.createConnection("");
                 Statement statement = connection.createStatement()) {
                statement.execute("SELECT reconcile_application_security_definer_privileges()");
            }
        }

        AuditDatabasePrivilegeAssessment recovered = probe.assess().block(timeout);
        assertThat(recovered).isNotNull();
        assertThat(recovered.violations()).isEmpty();
    }

    @Test
    void probeDetectsMissingRateCardRotationGrantAndReconcilerRestoresIt()
            throws SQLException {
        PostgresAuditDatabasePrivilegeProbe probe = new PostgresAuditDatabasePrivilegeProbe(
                runtimeDatabaseClient()
        );
        Duration timeout = Duration.ofSeconds(10);

        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute(
                    "REVOKE EXECUTE ON FUNCTION " + RATE_CARD_ROTATION_SIGNATURE
                            + " FROM qa_runtime"
            );
            assertThat(canExecute(
                    statement, "qa_runtime", RATE_CARD_ROTATION_SIGNATURE
            )).isFalse();
        }

        try {
            AuditDatabasePrivilegeAssessment drifted = probe.assess().block(timeout);
            assertThat(drifted).isNotNull();
            assertThat(drifted.violations())
                    .contains("EFFECTIVE_EXECUTE_MISMATCH:qa_runtime");
        } finally {
            try (Connection connection = POSTGRES.createConnection("");
                 Statement statement = connection.createStatement()) {
                statement.execute("SELECT reconcile_application_security_definer_privileges()");
            }
        }

        AuditDatabasePrivilegeAssessment recovered = probe.assess().block(timeout);
        assertThat(recovered).isNotNull();
        assertThat(recovered.violations()).isEmpty();
    }

    @Test
    void reconciliationFailsClosedForForeignDefaultAclAndFunctionOwner() throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE v430_foreign_default_owner NOLOGIN");
            statement.execute("""
                    ALTER DEFAULT PRIVILEGES FOR ROLE v430_foreign_default_owner
                    IN SCHEMA public GRANT EXECUTE ON FUNCTIONS TO qa_runtime
                    """);
            try {
                assertPrivilegeFailure(
                        statement,
                        "SELECT reconcile_application_security_definer_privileges()"
                );
            } finally {
                statement.execute("""
                        ALTER DEFAULT PRIVILEGES FOR ROLE v430_foreign_default_owner
                        IN SCHEMA public REVOKE EXECUTE ON FUNCTIONS FROM qa_runtime
                        """);
                statement.execute("DROP ROLE v430_foreign_default_owner");
            }

            statement.execute("CREATE ROLE v430_foreign_function_owner NOLOGIN");
            statement.execute("""
                    CREATE FUNCTION v430_foreign_security_definer_probe()
                    RETURNS VOID LANGUAGE sql SECURITY DEFINER AS 'SELECT NULL::void'
                    """);
            statement.execute("""
                    ALTER FUNCTION v430_foreign_security_definer_probe()
                    OWNER TO v430_foreign_function_owner
                    """);
            try {
                assertPrivilegeFailure(
                        statement,
                        "SELECT reconcile_application_security_definer_privileges()"
                );
            } finally {
                statement.execute("""
                        ALTER FUNCTION v430_foreign_security_definer_probe()
                        OWNER TO qa
                        """);
                statement.execute("DROP FUNCTION v430_foreign_security_definer_probe()");
                statement.execute("DROP ROLE v430_foreign_function_owner");
            }

            statement.execute("SELECT reconcile_application_security_definer_privileges()");
        }
    }

    private static int existingSignatures(Statement statement, List<String> signatures)
            throws SQLException {
        int existing = 0;
        for (String signature : signatures) {
            if (text(statement, "SELECT to_regprocedure('" + signature + "')::text") != null) {
                existing++;
            }
        }
        return existing;
    }

    private static long executableSecurityDefiners(Statement statement, String role)
            throws SQLException {
        return scalar(statement, """
                SELECT count(*)
                  FROM pg_proc procedure
                  JOIN pg_namespace namespace ON namespace.oid = procedure.pronamespace
                 WHERE namespace.nspname = 'public'
                   AND procedure.prosecdef
                   AND NOT EXISTS (
                       SELECT 1 FROM pg_depend dependency
                        WHERE dependency.classid = 'pg_proc'::regclass
                          AND dependency.objid = procedure.oid
                          AND dependency.deptype = 'e'
                   )
                   AND has_function_privilege('%s', procedure.oid, 'EXECUTE')
                """.formatted(role));
    }

    private static long publicExecutableSecurityDefiners(Statement statement) throws SQLException {
        return scalar(statement, """
                SELECT count(DISTINCT procedure.oid)
                  FROM pg_proc procedure
                  JOIN pg_namespace namespace ON namespace.oid = procedure.pronamespace
                  CROSS JOIN LATERAL aclexplode(COALESCE(
                      procedure.proacl,
                      acldefault('f', procedure.proowner)
                  )) privilege
                 WHERE namespace.nspname = 'public'
                   AND procedure.prosecdef
                   AND NOT EXISTS (
                       SELECT 1 FROM pg_depend dependency
                        WHERE dependency.classid = 'pg_proc'::regclass
                          AND dependency.objid = procedure.oid
                          AND dependency.deptype = 'e'
                   )
                   AND privilege.grantee = 0
                   AND privilege.privilege_type = 'EXECUTE'
                """);
    }

    private static long forbiddenDefaultExecuteGrants(Statement statement) throws SQLException {
        return scalar(statement, """
                SELECT count(*)
                  FROM pg_default_acl defaults
                  CROSS JOIN LATERAL aclexplode(defaults.defaclacl) privilege
                  LEFT JOIN pg_roles grantee ON grantee.oid = privilege.grantee
                 WHERE defaults.defaclnamespace = 'public'::regnamespace
                   AND defaults.defaclobjtype = 'f'
                   AND privilege.privilege_type = 'EXECUTE'
                   AND (privilege.grantee = 0 OR grantee.rolname = 'qa_runtime')
                """);
    }

    private static boolean canExecute(Statement statement, String role, String signature)
            throws SQLException {
        return bool(statement, "SELECT has_function_privilege('" + role + "', '"
                + signature + "', 'EXECUTE')");
    }

    private static DatabaseClient runtimeDatabaseClient() {
        ConnectionFactoryOptions options = ConnectionFactoryOptions
                .parse(POSTGRES.getJdbcUrl().replace("jdbc:", "r2dbc:"))
                .mutate()
                .option(USER, "qa_runtime")
                .option(PASSWORD, RUNTIME_PASSWORD)
                .build();
        return DatabaseClient.create(ConnectionFactories.get(options));
    }

    private static void assertPrivilegeFailure(Statement statement, String sql) {
        assertThatThrownBy(() -> statement.execute(sql))
                .isInstanceOf(SQLException.class)
                .extracting(error -> ((SQLException) error).getSQLState())
                .isEqualTo("42501");
    }

    private static long scalar(Statement statement, String sql) throws SQLException {
        try (ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private static boolean bool(Statement statement, String sql) throws SQLException {
        try (ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getBoolean(1);
        }
    }

    private static String text(Statement statement, String sql) throws SQLException {
        try (ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getString(1);
        }
    }
}
