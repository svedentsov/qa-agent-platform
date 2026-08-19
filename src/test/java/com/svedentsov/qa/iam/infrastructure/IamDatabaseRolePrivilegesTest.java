package com.svedentsov.qa.iam.infrastructure;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.testcontainers.containers.Container;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;
import org.testcontainers.images.builder.Transferable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static com.svedentsov.qa.testing.PostgresBaseline410Fixture.createSchedulerSourceTables;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class IamDatabaseRolePrivilegesPostgresTest {

    private static final String MIGRATION_USER = "qa_migrator";
    private static final String MIGRATION_PASSWORD = "migration-test-secret";
    private static final String RUNTIME_USER = "qa_runtime";
    private static final String RUNTIME_PASSWORD = "runtime-test-secret";
    private static final String RUNTIME_ROTATED_PASSWORD = "runtime-rotated-'secret";
    private static final String AUDIT_QUERY_USER = "qa_audit_query";
    private static final String AUDIT_QUERY_PASSWORD = "audit-query-test-secret";
    private static final String RETENTION_OPERATOR_USER = "qa_audit_retention_operator";
    private static final String RETENTION_OPERATOR_PASSWORD = "retention-test-secret";
    private static final String RETENTION_ROLE = "qa_audit_retention";

    private static final String BOOTSTRAP_SCRIPT = "/tmp/001-create-application-roles.sh";
    private static final String PURGE_SCRIPT = "/tmp/purge-iam-audit.sql";
    private static final String RETENTION_INPUT_ERROR =
            "IAM audit purge blocked: retention_days must be a decimal integer from 1 to 365";

    private static final DockerImageName PGVECTOR_IMAGE = DockerImageName
            .parse("pgvector/pgvector:pg16")
            .asCompatibleSubstituteFor("postgres");

    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(PGVECTOR_IMAGE)
            .withDatabaseName("qa_agent_platform_roles")
            .withUsername("qa")
            .withPassword("qa");

    @BeforeAll
    static void startPostgresAndCopyOperatorScripts() {
        POSTGRES.start();
        POSTGRES.copyFileToContainer(
                MountableFile.forHostPath(Path.of(
                        "scripts/postgres/init/001-create-application-roles.sh"
                ).toAbsolutePath()),
                BOOTSTRAP_SCRIPT
        );
        POSTGRES.copyFileToContainer(
                MountableFile.forHostPath(Path.of(
                        "scripts/postgres/maintenance/purge-iam-audit.sql"
                ).toAbsolutePath()),
                PURGE_SCRIPT
        );
    }

    @AfterAll
    static void stopPostgres() {
        POSTGRES.stop();
    }

    @Test
    @Order(1)
    void missingBootstrapSecretFailsBeforeAnyRoleIsProvisioned()
            throws IOException, InterruptedException, SQLException {
        Container.ExecResult result = bootstrap(
                RUNTIME_PASSWORD,
                RETENTION_OPERATOR_PASSWORD,
                "db-audit-query-password"
        );

        assertThat(result.getExitCode()).isNotZero();
        assertThat(result.getStderr())
                .contains("/run/secrets/db-audit-query-password")
                .contains("missing or unsafe")
                .doesNotContain(MIGRATION_PASSWORD, RUNTIME_PASSWORD, RETENTION_OPERATOR_PASSWORD);
        try (Connection admin = adminConnection(); Statement statement = admin.createStatement()) {
            assertThat(applicationRoleCount(statement)).isZero();
        }
    }

    @Test
    @Order(2)
    void exactBootstrapIsIdempotentBeforeAndAfterIamMigrations()
            throws IOException, InterruptedException, SQLException {
        assertBootstrapSucceeded(bootstrap(RUNTIME_PASSWORD, RETENTION_OPERATOR_PASSWORD, null));
        assertBootstrapSucceeded(bootstrap(RUNTIME_PASSWORD, RETENTION_OPERATOR_PASSWORD, null));

        Flyway throughIamSeed = Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), MIGRATION_USER, MIGRATION_PASSWORD)
                .baselineVersion("410")
                .target("412")
                .load();
        throughIamSeed.baseline();
        assertThat(throughIamSeed.migrate().migrationsExecuted).isEqualTo(2);

        try (Connection migrator = connection(MIGRATION_USER, MIGRATION_PASSWORD);
             Statement statement = migrator.createStatement()) {
            statement.execute("CREATE TABLE agent_j6_local_encryption_keys (id UUID PRIMARY KEY)");
            statement.execute("CREATE TABLE agent_j4_local_browser_receipts (id UUID PRIMARY KEY)");
            statement.execute("""
                    CREATE TABLE async_tasks (
                        id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                        session_id UUID,
                        status VARCHAR(50) NOT NULL,
                        error_message TEXT,
                        created_at TIMESTAMPTZ NOT NULL,
                        updated_at TIMESTAMPTZ NOT NULL
                    )
                    """);
            createSchedulerSourceTables(statement);
        }

        Flyway iamHead = Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), MIGRATION_USER, MIGRATION_PASSWORD)
                .baselineVersion("410")
                .target("415")
                .load();
        assertThat(iamHead.migrate().migrationsExecuted).isEqualTo(3);
        iamHead.validate();

        assertBootstrapSucceeded(bootstrap(RUNTIME_PASSWORD, RETENTION_OPERATOR_PASSWORD, null));
        assertBootstrapSucceeded(bootstrap(RUNTIME_PASSWORD, RETENTION_OPERATOR_PASSWORD, null));

        try (Connection admin = adminConnection(); Statement statement = admin.createStatement()) {
            assertThat(applicationRoleCount(statement)).isEqualTo(5);
            assertThat(scalar(statement, retentionMembershipCountSql())).isOne();
            assertThat(textScalar(statement, """
                    SELECT owner.rolname
                      FROM pg_namespace namespace
                      JOIN pg_roles owner ON owner.oid = namespace.nspowner
                     WHERE namespace.nspname = 'public'
                    """)).isEqualTo(MIGRATION_USER);
        }
    }

    @Test
    @Order(3)
    void loginRoleAttributesAndRetentionMembershipAreExact() throws SQLException {
        try (Connection admin = adminConnection(); Statement statement = admin.createStatement()) {
            for (String role : List.of(
                    MIGRATION_USER, RUNTIME_USER, AUDIT_QUERY_USER, RETENTION_OPERATOR_USER
            )) {
                assertThat(booleanScalar(statement, hardenedRoleSql(role, true)))
                        .as(role)
                        .isTrue();
            }
            assertThat(booleanScalar(statement, hardenedRoleSql(RETENTION_ROLE, false))).isTrue();
            assertThat(booleanScalar(statement, """
                    SELECT NOT membership.admin_option
                           AND NOT membership.inherit_option
                           AND membership.set_option
                      FROM pg_auth_members membership
                      JOIN pg_roles granted_role ON granted_role.oid = membership.roleid
                      JOIN pg_roles member_role ON member_role.oid = membership.member
                     WHERE granted_role.rolname = 'qa_audit_retention'
                       AND member_role.rolname = 'qa_audit_retention_operator'
                    """)).isTrue();
        }

        assertLogin(MIGRATION_USER, MIGRATION_PASSWORD);
        assertLogin(RUNTIME_USER, RUNTIME_PASSWORD);
        assertLogin(AUDIT_QUERY_USER, AUDIT_QUERY_PASSWORD);
        assertLogin(RETENTION_OPERATOR_USER, RETENTION_OPERATOR_PASSWORD);
        assertThatThrownBy(() -> connection(RETENTION_ROLE, RETENTION_OPERATOR_PASSWORD))
                .isInstanceOf(SQLException.class);

        try (Connection operator = connection(RETENTION_OPERATOR_USER, RETENTION_OPERATOR_PASSWORD);
             Statement statement = operator.createStatement()) {
            assertThat(booleanScalar(statement,
                    "SELECT pg_has_role(current_user, 'qa_audit_retention', 'SET')")).isTrue();
            assertThat(booleanScalar(statement,
                    "SELECT pg_has_role(current_user, 'qa_audit_retention', 'USAGE')")).isFalse();
            assertThatThrownBy(() -> statement.executeQuery(
                    "SELECT count(*) FROM iam_security_audit_events"
            )).isInstanceOf(SQLException.class).hasMessageContaining("permission denied");
            statement.execute("SET ROLE qa_audit_retention");
            assertThat(textScalar(statement, "SELECT current_user")).isEqualTo(RETENTION_ROLE);
            assertThat(scalar(statement, "SELECT count(*) FROM iam_security_audit_events")).isZero();
        }
    }

    @Test
    @Order(4)
    void runtimeUsesApplicationDataWithoutOwningOrBypassingProtectedBoundaries() throws SQLException {
        try (Connection runtime = connection(RUNTIME_USER, RUNTIME_PASSWORD);
             Statement statement = runtime.createStatement()) {
            assertThat(scalar(statement, "SELECT count(*) FROM iam_permissions")).isPositive();
            assertThat(statement.executeUpdate(
                    "UPDATE iam_authorization_state SET updated_at = now() WHERE singleton_id = 1"
            )).isEqualTo(1);

            assertDenied(statement, "CREATE TABLE runtime_escape (id UUID)");
            assertDenied(statement, "SELECT * FROM flyway_schema_history");
            assertDenied(statement, "SELECT * FROM agent_j6_local_encryption_keys");
            assertThat(scalar(statement, "SELECT count(*) FROM agent_j4_local_browser_receipts")).isZero();
            assertDenied(statement, """
                    INSERT INTO agent_j4_local_browser_receipts (id)
                    VALUES ('50000000-0000-0000-0000-000000000001')
                    """);
            assertThatThrownBy(() -> statement.execute("SET ROLE qa_audit_retention"))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("permission denied to set role");

            statement.executeUpdate("""
                    INSERT INTO iam_security_audit_events (id, event_type, actor_type, metadata)
                    VALUES ('40000000-0000-0000-0000-000000000001', 'ROLE_TEST', 'SYSTEM', '{}'::jsonb)
                    """);
            assertDenied(statement, """
                    UPDATE iam_security_audit_events SET reason = 'tamper'
                     WHERE id = '40000000-0000-0000-0000-000000000001'
                    """);
            assertDenied(statement, """
                    DELETE FROM iam_security_audit_events
                     WHERE id = '40000000-0000-0000-0000-000000000001'
                    """);
            assertDenied(statement, "TRUNCATE TABLE iam_security_audit_events");
        }
    }

    @Test
    @Order(5)
    void purgeDeletesOnlyRowsOlderThanTheValidatedCutoffAndAcceptsRangeBoundaries()
            throws SQLException, IOException, InterruptedException {
        Instant now = Instant.now();
        String old = "40000000-0000-0000-0000-000000000010";
        String fresh = "40000000-0000-0000-0000-000000000011";
        String justOlderThanBoundary = "40000000-0000-0000-0000-000000000012";
        String justFresherThanBoundary = "40000000-0000-0000-0000-000000000013";
        insertRuntimeEvent(old, now.minus(Duration.ofDays(31)));
        insertRuntimeEvent(fresh, now.minus(Duration.ofDays(29)));
        insertRuntimeEvent(justOlderThanBoundary,
                now.minus(Duration.ofDays(30)).minus(Duration.ofMinutes(1)));
        insertRuntimeEvent(justFresherThanBoundary,
                now.minus(Duration.ofDays(30)).plus(Duration.ofMinutes(1)));

        assertPurgeSucceeded(psqlPurge(RETENTION_OPERATOR_USER, RETENTION_OPERATOR_PASSWORD, "30"));
        assertEventPresence(old, false);
        assertEventPresence(fresh, true);
        assertEventPresence(justOlderThanBoundary, false);
        assertEventPresence(justFresherThanBoundary, true);

        String olderThan365 = "40000000-0000-0000-0000-000000000014";
        String fresherThan365 = "40000000-0000-0000-0000-000000000015";
        insertRuntimeEvent(olderThan365, now.minus(Duration.ofDays(366)));
        insertRuntimeEvent(fresherThan365, now.minus(Duration.ofDays(364)));
        assertPurgeSucceeded(psqlPurge(RETENTION_OPERATOR_USER, RETENTION_OPERATOR_PASSWORD, "365"));
        assertEventPresence(olderThan365, false);
        assertEventPresence(fresherThan365, true);

        String olderThanOne = "40000000-0000-0000-0000-000000000016";
        String fresherThanOne = "40000000-0000-0000-0000-000000000017";
        insertRuntimeEvent(olderThanOne, now.minus(Duration.ofDays(2)));
        insertRuntimeEvent(fresherThanOne, now.minus(Duration.ofHours(12)));
        assertPurgeSucceeded(psqlPurge(RETENTION_OPERATOR_USER, RETENTION_OPERATOR_PASSWORD, "1"));
        assertEventPresence(olderThanOne, false);
        assertEventPresence(fresherThanOne, true);
    }

    @Test
    @Order(6)
    void invalidRetentionInputIsSanitizedAndNeverDeletesRows()
            throws SQLException, IOException, InterruptedException {
        String sentinel = "40000000-0000-0000-0000-000000000020";
        insertRuntimeEvent(sentinel, Instant.now().minus(Duration.ofDays(400)));
        List<String> invalidInputs = List.of(
                "0",
                "-1",
                "366",
                "",
                "alpha",
                "1'); DELETE FROM iam_security_audit_events; --"
        );

        for (String input : invalidInputs) {
            long rowsBefore = auditEventCount();
            Container.ExecResult result = psqlPurge(
                    RETENTION_OPERATOR_USER,
                    RETENTION_OPERATOR_PASSWORD,
                    input
            );
            String output = result.getStdout() + System.lineSeparator() + result.getStderr();
            assertThat(result.getExitCode()).as("input=%s", input).isNotZero();
            assertThat(output).contains(RETENTION_INPUT_ERROR);
            if (!input.isEmpty()) {
                assertThat(output).doesNotContain(input);
            }
            assertThat(auditEventCount()).as("input=%s", input).isEqualTo(rowsBefore);
            assertEventPresence(sentinel, true);
        }
    }

    @Test
    @Order(7)
    void runtimeCannotInvokePurgeEvenWithValidInput()
            throws SQLException, IOException, InterruptedException {
        String sentinel = "40000000-0000-0000-0000-000000000021";
        insertRuntimeEvent(sentinel, Instant.now().minus(Duration.ofDays(40)));

        Container.ExecResult result = psqlPurge(RUNTIME_USER, RUNTIME_PASSWORD, "30");

        assertThat(result.getExitCode()).isNotZero();
        assertThat(result.getStderr())
                .contains("cannot SET ROLE qa_audit_retention")
                .contains("rerun role bootstrap")
                .doesNotContain(RUNTIME_PASSWORD);
        assertEventPresence(sentinel, true);
    }

    @Test
    @Order(8)
    void revokedRetentionPrivilegeFailsClosedUntilPrivilegeIsRestored()
            throws SQLException, IOException, InterruptedException {
        String sentinel = "40000000-0000-0000-0000-000000000022";
        insertRuntimeEvent(sentinel, Instant.now().minus(Duration.ofDays(40)));
        try (Connection admin = adminConnection(); Statement statement = admin.createStatement()) {
            statement.execute("REVOKE DELETE ON iam_security_audit_events FROM qa_audit_retention");
        }

        try {
            Container.ExecResult denied = psqlPurge(
                    RETENTION_OPERATOR_USER,
                    RETENTION_OPERATOR_PASSWORD,
                    "30"
            );
            assertThat(denied.getExitCode()).isNotZero();
            assertThat(denied.getStderr())
                    .contains("retention table grants are missing")
                    .contains("rerun role bootstrap")
                    .doesNotContain(RETENTION_OPERATOR_PASSWORD);
            assertEventPresence(sentinel, true);
        } finally {
            try (Connection admin = adminConnection(); Statement statement = admin.createStatement()) {
                statement.execute("GRANT DELETE ON iam_security_audit_events TO qa_audit_retention");
            }
        }

        assertPurgeSucceeded(psqlPurge(
                RETENTION_OPERATOR_USER,
                RETENTION_OPERATOR_PASSWORD,
                "30"
        ));
        assertEventPresence(sentinel, false);
    }

    @Test
    @Order(9)
    void bootstrapRotatesRuntimeCredentialWithoutDuplicatingRolesOrMembership()
            throws IOException, InterruptedException, SQLException {
        assertBootstrapSucceeded(bootstrap(
                RUNTIME_ROTATED_PASSWORD,
                RETENTION_OPERATOR_PASSWORD,
                null
        ));

        assertThatThrownBy(() -> connection(RUNTIME_USER, RUNTIME_PASSWORD))
                .isInstanceOf(SQLException.class);
        assertLogin(RUNTIME_USER, RUNTIME_ROTATED_PASSWORD);

        assertBootstrapSucceeded(bootstrap(
                RUNTIME_ROTATED_PASSWORD,
                RETENTION_OPERATOR_PASSWORD,
                null
        ));
        try (Connection admin = adminConnection(); Statement statement = admin.createStatement()) {
            assertThat(applicationRoleCount(statement)).isEqualTo(5);
            assertThat(scalar(statement, retentionMembershipCountSql())).isOne();
        }
    }

    private static Container.ExecResult bootstrap(
            String runtimePassword,
            String retentionPassword,
            String omittedSecretFile
    ) throws IOException, InterruptedException {
        provisionBootstrapSecrets(
                runtimePassword,
                retentionPassword,
                omittedSecretFile
        );
        List<String> command = new ArrayList<>();
        command.add("env");
        command.add("POSTGRES_DB=" + POSTGRES.getDatabaseName());
        command.add("POSTGRES_USER=" + POSTGRES.getUsername());
        command.add("bash");
        command.add(BOOTSTRAP_SCRIPT);
        return POSTGRES.execInContainer(command.toArray(String[]::new));
    }

    private static void provisionBootstrapSecrets(
            String runtimePassword,
            String retentionPassword,
            String omittedSecretFile
    ) throws IOException, InterruptedException {
        Container.ExecResult prepared = POSTGRES.execInContainer(
                "sh",
                "-c",
                "mkdir -p /run/secrets && "
                        + "rm -f /run/secrets/db-migration-password "
                        + "/run/secrets/db-runtime-password "
                        + "/run/secrets/db-audit-query-password "
                        + "/run/secrets/db-audit-retention-password"
        );
        if (prepared.getExitCode() != 0) {
            throw new IllegalStateException(prepared.getStderr());
        }
        copySecret("db-migration-password", MIGRATION_PASSWORD, omittedSecretFile);
        copySecret("db-runtime-password", runtimePassword, omittedSecretFile);
        copySecret("db-audit-query-password", AUDIT_QUERY_PASSWORD, omittedSecretFile);
        copySecret("db-audit-retention-password", retentionPassword, omittedSecretFile);
    }

    private static void copySecret(
            String fileName,
            String value,
            String omittedSecretFile
    ) {
        if (!fileName.equals(omittedSecretFile)) {
            POSTGRES.copyFileToContainer(
                    Transferable.of(value.getBytes(StandardCharsets.UTF_8), 0600),
                    "/run/secrets/" + fileName
            );
        }
    }

    private static Container.ExecResult psqlPurge(
            String username,
            String password,
            String retentionDays
    ) throws IOException, InterruptedException {
        return POSTGRES.execInContainer(
                "env",
                "PGPASSWORD=" + password,
                "psql",
                "--no-psqlrc",
                "--quiet",
                "--set=ON_ERROR_STOP=1",
                "--set=retention_days=" + retentionDays,
                "--host=localhost",
                "--username=" + username,
                "--dbname=" + POSTGRES.getDatabaseName(),
                "--file=" + PURGE_SCRIPT
        );
    }

    private static void assertBootstrapSucceeded(Container.ExecResult result) {
        assertThat(result.getExitCode())
                .as(result.getStdout() + System.lineSeparator() + result.getStderr())
                .isZero();
    }

    private static void assertPurgeSucceeded(Container.ExecResult result) {
        assertThat(result.getExitCode())
                .as(result.getStdout() + System.lineSeparator() + result.getStderr())
                .isZero();
    }

    private static void insertRuntimeEvent(String id, Instant occurredAt) throws SQLException {
        try (Connection runtime = connection(RUNTIME_USER, RUNTIME_PASSWORD);
             PreparedStatement statement = runtime.prepareStatement("""
                     INSERT INTO iam_security_audit_events (
                         id, occurred_at, event_type, actor_type, metadata
                     ) VALUES (?::uuid, ?, 'PURGE_SCRIPT_TEST', 'SYSTEM', '{}'::jsonb)
                     """)) {
            statement.setString(1, id);
            statement.setTimestamp(2, Timestamp.from(occurredAt));
            assertThat(statement.executeUpdate()).isOne();
        }
    }

    private static void assertEventPresence(String id, boolean expected) throws SQLException {
        try (Connection admin = adminConnection();
             PreparedStatement statement = admin.prepareStatement("""
                     SELECT count(*) FROM iam_security_audit_events WHERE id = ?::uuid
                     """)) {
            statement.setString(1, id);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                assertThat(result.getLong(1)).isEqualTo(expected ? 1L : 0L);
            }
        }
    }

    private static long auditEventCount() throws SQLException {
        try (Connection admin = adminConnection(); Statement statement = admin.createStatement()) {
            return scalar(statement, "SELECT count(*) FROM iam_security_audit_events");
        }
    }

    private static void assertLogin(String username, String password) throws SQLException {
        try (Connection connection = connection(username, password);
             Statement statement = connection.createStatement()) {
            assertThat(textScalar(statement, "SELECT current_user")).isEqualTo(username);
        }
    }

    private static long applicationRoleCount(Statement statement) throws SQLException {
        return scalar(statement, """
                SELECT count(*) FROM pg_roles
                 WHERE rolname IN (
                     'qa_migrator', 'qa_runtime', 'qa_audit_query',
                     'qa_audit_retention', 'qa_audit_retention_operator'
                 )
                """);
    }

    private static String retentionMembershipCountSql() {
        return """
                SELECT count(*)
                  FROM pg_auth_members membership
                  JOIN pg_roles granted_role ON granted_role.oid = membership.roleid
                  JOIN pg_roles member_role ON member_role.oid = membership.member
                 WHERE granted_role.rolname = 'qa_audit_retention'
                   AND member_role.rolname = 'qa_audit_retention_operator'
                """;
    }

    private static String hardenedRoleSql(String role, boolean loginExpected) {
        return """
                SELECT rolcanlogin = %s
                       AND NOT rolsuper
                       AND NOT rolcreatedb
                       AND NOT rolcreaterole
                       AND NOT rolinherit
                       AND NOT rolreplication
                       AND NOT rolbypassrls
                  FROM pg_roles
                 WHERE rolname = '%s'
                """.formatted(loginExpected, role);
    }

    private static boolean booleanScalar(Statement statement, String sql) throws SQLException {
        try (ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getBoolean(1);
        }
    }

    private static String textScalar(Statement statement, String sql) throws SQLException {
        try (ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getString(1);
        }
    }

    private static void assertDenied(Statement statement, String sql) {
        assertThatThrownBy(() -> statement.execute(sql))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("permission denied");
    }

    private static long scalar(Statement statement, String sql) throws SQLException {
        try (ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private static Connection adminConnection() throws SQLException {
        return connection(POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    private static Connection connection(String username, String password) throws SQLException {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), username, password);
    }
}
