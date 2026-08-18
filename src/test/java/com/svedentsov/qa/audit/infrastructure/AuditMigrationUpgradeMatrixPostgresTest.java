package com.svedentsov.qa.audit.infrastructure;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import static com.svedentsov.qa.audit.testing.AuditPostgresBaseline410Fixture.createSchedulerSourceTables;
import static org.assertj.core.api.Assertions.assertThat;

/** Exercises forward-only Audit upgrades from every populated IAM release boundary. */
class AuditMigrationUpgradeMatrixPostgresTest {

    private static final String USER_ID = "94000000-0000-0000-0000-000000000001";
    private static final String HISTORICAL_AUDIT_ID = "94000000-0000-0000-0000-000000000002";
    private static final String POST_UPGRADE_AUDIT_ID = "94000000-0000-0000-0000-000000000003";
    private static final String LEGACY_TASK_ID = "94000000-0000-0000-0000-000000000004";
    private static final String AUTHORIZED_TASK_ID = "94000000-0000-0000-0000-000000000005";
    private static final String ROLE_ID = "94000000-0000-0000-0000-000000000006";

    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform_audit_upgrade_admin")
            .withUsername("qa")
            .withPassword("qa");

    @BeforeAll
    static void startPostgresAndRoles() throws SQLException {
        POSTGRES.start();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
            statement.execute("CREATE ROLE qa_audit_query NOLOGIN");
            statement.execute("CREATE ROLE qa_audit_retention NOLOGIN");
            statement.execute("""
                    CREATE ROLE qa_audit_retention_operator LOGIN PASSWORD 'retention-upgrade-test'
                    """);
        }
    }

    @AfterAll
    static void stopPostgres() {
        POSTGRES.stop();
    }

    @Test
    void upgradesPopulatedV411ThroughV415DatabasesWithoutDataOrPrivilegeRegression() throws Exception {
        for (int target = 411; target <= 415; target++) {
            verifyUpgradeFrom(target);
        }
    }

    private void verifyUpgradeFrom(int target) throws Exception {
        String database = "audit_upgrade_v" + target;
        try (Connection admin = POSTGRES.createConnection("");
             Statement statement = admin.createStatement()) {
            statement.execute("CREATE DATABASE " + database);
        }

        String jdbcUrl = jdbcUrl(database);
        prepareV410Baseline(jdbcUrl);
        Flyway throughTarget = Flyway.configure()
                .dataSource(jdbcUrl, POSTGRES.getUsername(), POSTGRES.getPassword())
                .baselineVersion("410")
                .target(MigrationVersion.fromVersion(Integer.toString(target)))
                .load();
        throughTarget.baseline();
        assertThat(throughTarget.migrate().migrationsExecuted)
                .as("migrations through V%s", target)
                .isEqualTo(target - 410);
        seedTargetState(jdbcUrl, target);

        Flyway throughHead = Flyway.configure()
                .dataSource(jdbcUrl, POSTGRES.getUsername(), POSTGRES.getPassword())
                .baselineVersion("410")
                .target("430")
                .load();
        assertThat(throughHead.migrate().migrationsExecuted)
                .as("remaining migrations from V%s through V430", target)
                .isEqualTo(430 - target);
        throughHead.validate();
        assertThat(throughHead.migrate().migrationsExecuted).isZero();

        assertPreservedAndHardened(jdbcUrl, target);
    }

    private void prepareV410Baseline(String jdbcUrl) throws SQLException {
        try (Connection connection = connection(jdbcUrl);
             Statement statement = connection.createStatement()) {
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
            statement.executeUpdate("""
                    INSERT INTO async_tasks (id, status, created_at, updated_at)
                    VALUES ('%s', 'PENDING', now() - interval '1 day', now() - interval '1 day')
                    """.formatted(LEGACY_TASK_ID));
            createSchedulerSourceTables(statement);
        }
    }

    private void seedTargetState(String jdbcUrl, int target) throws SQLException {
        try (Connection connection = connection(jdbcUrl);
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    INSERT INTO iam_roles (id, code, name, description)
                    VALUES (
                        '%s', 'UPGRADE_FIXTURE_ROLE', 'Upgrade fixture role',
                        'Keeps the populated upgrade fixture valid across every IAM boundary'
                    )
                    """.formatted(ROLE_ID));
            statement.executeUpdate("""
                    INSERT INTO iam_users (
                        id, username, normalized_username, email, normalized_email,
                        display_name, password_hash, status
                    ) VALUES (
                        '%s', 'upgrade.user@example.test', 'upgrade.user@example.test',
                        'upgrade.user@example.test', 'upgrade.user@example.test',
                        'Upgrade Fixture', '{noop}upgrade-fixture', 'DISABLED'
                    )
                    """.formatted(USER_ID));
            statement.executeUpdate("""
                    INSERT INTO iam_user_roles (user_id, role_id, reason)
                    VALUES ('%s', '%s', 'populated upgrade fixture')
                    """.formatted(USER_ID, ROLE_ID));
            statement.executeUpdate("""
                    UPDATE iam_users SET status = 'ACTIVE' WHERE id = '%s'
                    """.formatted(USER_ID));
            statement.executeUpdate("""
                    INSERT INTO iam_security_audit_events (
                        id, occurred_at, event_type, actor_user_id, actor_username,
                        actor_type, target_type, target_id, metadata
                    ) VALUES (
                        '%s', now() - interval '1 day', 'USER_PASSWORD_CHANGED',
                        '%s', 'upgrade.user@example.test', 'HUMAN', 'USER', '%s', '{}'::jsonb
                    )
                    """.formatted(HISTORICAL_AUDIT_ID, USER_ID, USER_ID));

            if (target >= 412) {
                statement.executeUpdate("""
                        INSERT INTO iam_permissions (
                            code, category, name, risk_level, audience, grant_policy
                        ) VALUES (
                            'UPGRADE_FIXTURE', 'TEST', 'Upgrade fixture permission',
                            'LOW', 'INTERNAL', 'NON_ASSIGNABLE'
                        )
                        """);
            }
            if (target >= 414) {
                statement.executeUpdate("""
                        INSERT INTO async_tasks (
                            id, status, created_at, updated_at,
                            actor_user_id, authorization_stamp, required_permission,
                            resource_scope_type, resource_scope_id, authorization_captured_at
                        ) VALUES (
                            '%s', 'PENDING', now(), now(),
                            '%s', 'upgrade-auth-stamp', 'PLATFORM_USE',
                            'INSTANCE', 'platform', now()
                        )
                        """.formatted(AUTHORIZED_TASK_ID, USER_ID));
            }
            if (target >= 415) {
                statement.executeUpdate("""
                        INSERT INTO iam_legacy_identity_mappings (
                            source_relation, source_column, legacy_identity,
                            user_id, approved_by, reason
                        ) VALUES (
                            'legacy.audit_log', 'actor', 'upgrade-legacy-user',
                            '%s', '%s', 'Approved upgrade fixture mapping'
                        )
                        """.formatted(USER_ID, USER_ID));
            }
        }
    }

    private void assertPreservedAndHardened(String jdbcUrl, int target) throws SQLException {
        try (Connection connection = connection(jdbcUrl);
             Statement statement = connection.createStatement()) {
            assertThat(text(statement, """
                    SELECT version FROM flyway_schema_history
                     WHERE success ORDER BY installed_rank DESC LIMIT 1
                    """)).as("Flyway HEAD from V%s", target).isEqualTo("430");
            assertThat(scalar(statement, "SELECT count(*) FROM iam_users WHERE id = '" + USER_ID + "'"))
                    .isOne();
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM iam_users u
                      JOIN iam_user_roles ur ON ur.user_id = u.id
                      JOIN iam_roles r ON r.id = ur.role_id
                     WHERE u.id = '%s'
                       AND u.status = 'ACTIVE'
                       AND r.code = 'UPGRADE_FIXTURE_ROLE'
                       AND NOT r.is_archived
                    """.formatted(USER_ID))).isOne();
            assertThat(scalar(statement, """
                    SELECT count(*) FROM iam_security_audit_events
                     WHERE id = '%s' AND occurred_at < now() - interval '23 hours'
                    """.formatted(HISTORICAL_AUDIT_ID))).isOne();
            assertThat(scalar(statement, """
                    SELECT count(*) FROM async_tasks
                     WHERE id = '%s' AND actor_user_id IS NULL AND authorization_stamp IS NULL
                    """.formatted(LEGACY_TASK_ID))).isOne();
            assertThat(scalar(statement, "SELECT count(*) FROM audit_source_expectations"))
                    .as("V423-V430 do not synthesize expectations without matching source rows")
                    .isZero();

            if (target >= 412) {
                assertThat(scalar(statement, """
                        SELECT count(*) FROM iam_permissions WHERE code = 'UPGRADE_FIXTURE'
                        """)).isOne();
            }
            if (target >= 414) {
                assertThat(scalar(statement, """
                        SELECT count(*) FROM async_tasks
                         WHERE id = '%s' AND actor_user_id = '%s'
                           AND required_permission = 'PLATFORM_USE'
                           AND resource_scope_type = 'INSTANCE'
                        """.formatted(AUTHORIZED_TASK_ID, USER_ID))).isOne();
            }
            if (target >= 415) {
                assertThat(scalar(statement, """
                        SELECT count(*) FROM iam_legacy_identity_mappings
                         WHERE source_relation = 'legacy.audit_log'
                           AND normalized_legacy_identity = 'upgrade-legacy-user'
                        """)).isOne();
            }

            assertThat(bool(statement, """
                    SELECT has_table_privilege('qa_runtime', 'audit_source_expectations', 'SELECT')
                    """)).isTrue();
            assertThat(bool(statement, """
                    SELECT has_table_privilege('qa_runtime', 'audit_source_expectations', 'INSERT')
                    """)).isFalse();
            assertThat(bool(statement, """
                    SELECT has_table_privilege('qa_audit_query', 'audit_events', 'SELECT')
                    """)).isTrue();
            assertThat(bool(statement, """
                    SELECT has_table_privilege('qa_audit_query', 'audit_events', 'DELETE')
                    """)).isFalse();

            statement.executeUpdate("""
                    INSERT INTO iam_security_audit_events (
                        id, occurred_at, event_type, actor_user_id, actor_username,
                        actor_type, target_type, target_id, metadata
                    ) VALUES (
                        '%s', now(), 'USER_PASSWORD_CHANGED',
                        '%s', 'upgrade.user@example.test', 'HUMAN', 'USER', '%s', '{}'::jsonb
                    )
                    """.formatted(POST_UPGRADE_AUDIT_ID, USER_ID, USER_ID));
            assertThat(scalar(statement, """
                    SELECT count(*) FROM audit_source_expectations
                     WHERE source_system = 'iam'
                       AND source_record_id = '%s'
                       AND expected_event_type = 'access.user.password_changed'
                    """.formatted(POST_UPGRADE_AUDIT_ID))).isOne();
        }
    }

    private String jdbcUrl(String database) {
        return "jdbc:postgresql://%s:%d/%s".formatted(
                POSTGRES.getHost(),
                POSTGRES.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT),
                database
        );
    }

    private Connection connection(String jdbcUrl) throws SQLException {
        return DriverManager.getConnection(jdbcUrl, POSTGRES.getUsername(), POSTGRES.getPassword());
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
