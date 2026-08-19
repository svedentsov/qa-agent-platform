package com.svedentsov.qa.iam.infrastructure;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static com.svedentsov.qa.audit.testing.AuditPostgresBaseline410Fixture.createSchedulerSourceTables;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IamMigrationPostgresTest {

    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform_iam")
            .withUsername("qa")
            .withPassword("qa");

    @BeforeAll
    static void migrate() throws SQLException {
        postgres.start();
        createPreIamAsyncTaskTable();
        Flyway flyway = Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                // This class proves the bounded V411-V415 IAM bootstrap and
                // legacy-identity maintenance contract. Current-head IAM behavior
                // is covered by IamProvisioningPostgresTest in the same gate.
                .baselineVersion("410")
                .target("415")
                .load();
        flyway.baseline();
        flyway.migrate();
    }

    private static void createPreIamAsyncTaskTable() throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("""
                    CREATE TABLE async_tasks (
                        id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                        session_id UUID,
                        status VARCHAR(50) NOT NULL,
                        error_message TEXT,
                        created_at TIMESTAMP WITH TIME ZONE NOT NULL,
                        updated_at TIMESTAMP WITH TIME ZONE NOT NULL
                    )
                    """);
            createSchedulerSourceTables(statement);
        }
    }

    @AfterAll
    static void stopPostgres() {
        postgres.stop();
    }

    @Test
    void schemaSeedAndDatabaseSecurityInvariantsAreExecutable() throws Exception {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            resetIamUsers(statement);
            assertThat(scalar(statement, "SELECT count(*) FROM iam_permissions")).isEqualTo(20L);
            assertThat(scalar(statement, "SELECT count(*) FROM iam_roles WHERE code IN ('ADMIN', 'USER')"))
                    .isEqualTo(2L);
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM iam_role_permissions rp
                      JOIN iam_roles r ON r.id = rp.role_id
                      JOIN iam_permissions p ON p.id = rp.permission_id
                     WHERE r.code = 'USER' AND p.code = 'PLATFORM_USE'
                    """)).isEqualTo(1L);

            inTransaction(connection, () -> {
                statement.executeUpdate("""
                        INSERT INTO iam_users (
                            id, username, normalized_username, display_name, password_hash
                        ) VALUES (
                            '20000000-0000-0000-0000-000000000001',
                            'first-admin', 'first-admin', 'First Admin', '{argon2}test'
                        )
                        """);
                statement.executeUpdate("""
                        INSERT INTO iam_user_roles (user_id, role_id, reason)
                        SELECT '20000000-0000-0000-0000-000000000001', id, 'integration test'
                          FROM iam_roles WHERE code = 'ADMIN'
                        """);
            });

            assertThatThrownBy(() -> statement.executeUpdate("""
                    UPDATE iam_users SET status = 'DISABLED'
                     WHERE id = '20000000-0000-0000-0000-000000000001'
                    """))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("at least one active administrator is required");

            assertThatThrownBy(() -> statement.executeUpdate("""
                    DELETE FROM iam_user_roles
                     WHERE user_id = '20000000-0000-0000-0000-000000000001'
                       AND role_id = (SELECT id FROM iam_roles WHERE code = 'ADMIN')
                    """))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("at least one active administrator is required");

            assertThatThrownBy(() -> statement.executeUpdate("""
                    INSERT INTO iam_users (
                        username, normalized_username, display_name, password_hash
                    ) VALUES ('FIRST-ADMIN', 'first-admin', 'Duplicate', '{argon2}test')
                    """))
                    .isInstanceOf(SQLException.class);

            assertThatThrownBy(() -> inTransaction(connection, () -> statement.executeUpdate("""
                    INSERT INTO iam_users (
                        id, username, normalized_username, display_name, password_hash
                    ) VALUES (
                        '20000000-0000-0000-0000-000000000004',
                        'roleless-user', 'roleless-user', 'Roleless User', '{argon2}test'
                    )
                    """)))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("active human user must have at least one active role");

            inTransaction(connection, () -> {
                statement.executeUpdate("""
                        INSERT INTO iam_users (
                            id, username, normalized_username, email, normalized_email,
                            display_name, password_hash
                        ) VALUES (
                            '20000000-0000-0000-0000-000000000002',
                            'ordinary-user', 'ordinary-user', 'ordinary@example.test',
                            'ordinary@example.test', 'Ordinary User', '{argon2}test'
                        )
                        """);
                statement.executeUpdate("""
                        INSERT INTO iam_user_roles (user_id, role_id, reason)
                        SELECT '20000000-0000-0000-0000-000000000002', id, 'integration test'
                          FROM iam_roles WHERE code = 'USER'
                        """);
            });
            assertThatThrownBy(() -> statement.executeUpdate("""
                    INSERT INTO iam_users (
                        username, normalized_username, display_name, password_hash, status
                    ) VALUES (
                        'ordinary@example.test', 'ordinary@example.test',
                        'Ambiguous Login', '{argon2}test', 'DISABLED'
                    )
                    """))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("login identifier is already used by another account");
            assertThatThrownBy(() -> statement.executeUpdate("""
                    INSERT INTO iam_user_permissions (user_id, permission_id)
                    SELECT '20000000-0000-0000-0000-000000000002', id
                      FROM iam_permissions WHERE code = 'IAM_USERS_MANAGE'
                    """))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("not allowed as a direct human grant");

            statement.executeUpdate("""
                    INSERT INTO iam_security_audit_events (
                        id, event_type, actor_type, metadata
                    ) VALUES (
                        '30000000-0000-0000-0000-000000000001',
                        'INTEGRATION_TEST', 'SYSTEM', '{}'::jsonb
                    )
                    """);
            assertThatThrownBy(() -> statement.executeUpdate("""
                    UPDATE iam_security_audit_events SET reason = 'tamper'
                     WHERE id = '30000000-0000-0000-0000-000000000001'
                    """))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("append-only");
        }
    }

    @Test
    void concurrentAdminDeactivationCannotRemoveBothActiveAdministrators() throws Exception {
        try (Connection setup = postgres.createConnection("");
             Statement statement = setup.createStatement()) {
            resetIamUsers(statement);
            inTransaction(setup, () -> {
                statement.executeUpdate("""
                        INSERT INTO iam_users (
                            id, username, normalized_username, display_name, password_hash
                        ) VALUES
                            ('21000000-0000-0000-0000-000000000001',
                             'concurrent-admin-one', 'concurrent-admin-one', 'Concurrent Admin One', '{argon2}test'),
                            ('21000000-0000-0000-0000-000000000002',
                             'concurrent-admin-two', 'concurrent-admin-two', 'Concurrent Admin Two', '{argon2}test')
                        """);
                statement.executeUpdate("""
                        INSERT INTO iam_user_roles (user_id, role_id, reason)
                        SELECT u.id, r.id, 'concurrent invariant test'
                          FROM iam_users u
                          CROSS JOIN iam_roles r
                         WHERE u.id IN (
                             '21000000-0000-0000-0000-000000000001',
                             '21000000-0000-0000-0000-000000000002'
                         ) AND r.code = 'ADMIN'
                        """);
            });
        }

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try (Connection first = postgres.createConnection("");
             Connection second = postgres.createConnection("")) {
            first.setAutoCommit(false);
            second.setAutoCommit(false);

            CompletableFuture<ConcurrentAdminUpdate> firstAttempt = CompletableFuture.supplyAsync(
                    () -> disableAdmin(first, "21000000-0000-0000-0000-000000000001", "first", start),
                    executor
            );
            CompletableFuture<ConcurrentAdminUpdate> secondAttempt = CompletableFuture.supplyAsync(
                    () -> disableAdmin(second, "21000000-0000-0000-0000-000000000002", "second", start),
                    executor
            );

            start.countDown();
            ConcurrentAdminUpdate winner = (ConcurrentAdminUpdate) CompletableFuture
                    .anyOf(firstAttempt, secondAttempt)
                    .get(15, TimeUnit.SECONDS);
            assertThat(winner.succeeded()).isTrue();
            if (winner.label().equals("first")) {
                first.commit();
            } else {
                second.commit();
            }

            List<ConcurrentAdminUpdate> attempts = List.of(
                    firstAttempt.get(15, TimeUnit.SECONDS),
                    secondAttempt.get(15, TimeUnit.SECONDS)
            );
            assertThat(attempts.stream().filter(ConcurrentAdminUpdate::succeeded).toList()).hasSize(1);
            assertThat(attempts.stream().filter(result -> !result.succeeded()).toList())
                    .singleElement()
                    .satisfies(result -> assertThat(result.errorMessage())
                            .contains("at least one active administrator is required"));

            first.rollback();
            second.rollback();
        } finally {
            executor.shutdownNow();
        }

        try (Connection verification = postgres.createConnection("");
             Statement statement = verification.createStatement()) {
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM iam_users u
                      JOIN iam_user_roles ur ON ur.user_id = u.id
                      JOIN iam_roles r ON r.id = ur.role_id
                     WHERE r.code = 'ADMIN'
                       AND u.status = 'ACTIVE'
                       AND u.account_type = 'HUMAN'
                       AND u.interactive_login_allowed
                    """)).isEqualTo(1L);
        }
    }

    @Test
    void concurrentUsernameAndEmailUpdatesCannotCreateAmbiguousLogin() throws Exception {
        try (Connection setup = postgres.createConnection("");
             Statement statement = setup.createStatement()) {
            resetIamUsers(statement);
            statement.executeUpdate("""
                    INSERT INTO iam_users (
                        id, username, normalized_username, display_name, password_hash, status
                    ) VALUES
                        ('22000000-0000-0000-0000-000000000001',
                         'namespace-one', 'namespace-one', 'Namespace One', '{argon2}test', 'DISABLED'),
                        ('22000000-0000-0000-0000-000000000002',
                         'namespace-two', 'namespace-two', 'Namespace Two', '{argon2}test', 'DISABLED')
                    """);
        }

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try (Connection usernameConnection = postgres.createConnection("");
             Connection emailConnection = postgres.createConnection("")) {
            usernameConnection.setAutoCommit(false);
            emailConnection.setAutoCommit(false);

            CompletableFuture<ConcurrentIdentityUpdate> usernameAttempt = CompletableFuture.supplyAsync(
                    () -> assignSharedLoginIdentifier(
                            usernameConnection,
                            "22000000-0000-0000-0000-000000000001",
                            "username",
                            true,
                            start
                    ),
                    executor
            );
            CompletableFuture<ConcurrentIdentityUpdate> emailAttempt = CompletableFuture.supplyAsync(
                    () -> assignSharedLoginIdentifier(
                            emailConnection,
                            "22000000-0000-0000-0000-000000000002",
                            "email",
                            false,
                            start
                    ),
                    executor
            );

            start.countDown();
            ConcurrentIdentityUpdate winner = (ConcurrentIdentityUpdate) CompletableFuture
                    .anyOf(usernameAttempt, emailAttempt)
                    .get(15, TimeUnit.SECONDS);
            assertThat(winner.succeeded()).isTrue();
            if (winner.label().equals("username")) {
                usernameConnection.commit();
            } else {
                emailConnection.commit();
            }

            List<ConcurrentIdentityUpdate> attempts = List.of(
                    usernameAttempt.get(15, TimeUnit.SECONDS),
                    emailAttempt.get(15, TimeUnit.SECONDS)
            );
            assertThat(attempts.stream().filter(ConcurrentIdentityUpdate::succeeded).toList()).hasSize(1);
            assertThat(attempts.stream().filter(result -> !result.succeeded()).toList())
                    .singleElement()
                    .satisfies(result -> assertThat(result.errorMessage())
                            .contains("login identifier is already used by another account"));

            usernameConnection.rollback();
            emailConnection.rollback();
        } finally {
            executor.shutdownNow();
        }

        try (Connection verification = postgres.createConnection("");
             Statement statement = verification.createStatement()) {
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM iam_users
                     WHERE normalized_username = 'shared-login@example.test'
                        OR normalized_email = 'shared-login@example.test'
                    """)).isEqualTo(1L);
        }
    }

    @Test
    void legacyIdentityBackfillReportsUnknownValuesAndAppliesOnlyApprovedMappings() throws Exception {
        String reportScript = Files.readString(Path.of(
                "scripts/postgres/maintenance/report-legacy-identities.sql"
        ));
        String applyScript = Files.readString(Path.of(
                "scripts/postgres/maintenance/apply-legacy-identity-backfill.sql"
        ));
        String userId = "20000000-0000-0000-0000-000000000003";

        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("DROP TABLE IF EXISTS legacy_actor_fixture");
            statement.execute("""
                    CREATE TABLE legacy_actor_fixture (
                        id BIGSERIAL PRIMARY KEY,
                        created_by TEXT,
                        updated_by VARCHAR(100)
                    )
                    """);
            inTransaction(connection, () -> {
                statement.executeUpdate("""
                        INSERT INTO iam_users (
                            id, username, normalized_username, display_name, password_hash
                        ) VALUES (
                            '20000000-0000-0000-0000-000000000003',
                            'legacy.alice', 'legacy.alice', 'Legacy Alice', '{argon2}test'
                        )
                        """);
                statement.executeUpdate("""
                        INSERT INTO iam_user_roles (user_id, role_id, reason)
                        SELECT '20000000-0000-0000-0000-000000000003', id, 'legacy integration test'
                          FROM iam_roles WHERE code = 'USER'
                        """);
            });
            statement.executeUpdate("""
                    INSERT INTO legacy_actor_fixture (created_by, updated_by)
                    VALUES ('Legacy.Alice', 'orphan-owner'), ('Legacy.Alice', 'orphan-owner')
                    """);

            statement.execute(reportScript);
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM pg_temp.iam_legacy_identity_backfill_report
                     WHERE status = 'RESOLVED'
                       AND resolution_method = 'NORMALIZED_USERNAME'
                       AND resolved_user_id = '20000000-0000-0000-0000-000000000003'
                    """)).isEqualTo(1L);
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM pg_temp.iam_legacy_identity_backfill_report
                     WHERE status = 'UNRESOLVED' AND legacy_value = 'orphan-owner'
                    """)).isEqualTo(1L);

            assertThatThrownBy(() -> statement.execute(applyScript))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("legacy identity backfill blocked");
            assertThat(scalar(statement, """
                    SELECT count(*) FROM legacy_actor_fixture
                     WHERE created_by = 'Legacy.Alice' AND updated_by = 'orphan-owner'
                    """)).isEqualTo(2L);

            statement.executeUpdate("""
                    INSERT INTO iam_legacy_identity_mappings (
                        source_relation, source_column, legacy_identity,
                        user_id, approved_by, reason
                    ) VALUES (
                        'public.legacy_actor_fixture', 'updated_by', 'orphan-owner',
                        '20000000-0000-0000-0000-000000000003',
                        '20000000-0000-0000-0000-000000000003',
                        'approved integration-test legacy alias'
                    )
                    """);

            statement.execute(reportScript);
            long unresolvedIdentityCount = scalar(statement, """
                    SELECT count(*)
                      FROM pg_temp.iam_legacy_identity_backfill_report
                     WHERE status <> 'RESOLVED' OR resolved_user_id IS NULL
                    """);
            String unresolvedIdentities = textScalar(statement, """
                    SELECT coalesce(string_agg(
                        source_relation || '.' || source_column || '=' || legacy_value
                            || '[' || status || ']', ', ' ORDER BY source_relation, source_column,
                            legacy_value
                    ), '<none>')
                      FROM pg_temp.iam_legacy_identity_backfill_report
                     WHERE status <> 'RESOLVED' OR resolved_user_id IS NULL
                    """);
            assertThat(unresolvedIdentityCount)
                    .as("unresolved legacy identities after approved mapping: %s", unresolvedIdentities)
                    .isZero();
            statement.execute(applyScript);

            assertThat(scalar(statement, """
                    SELECT count(*) FROM legacy_actor_fixture
                     WHERE created_by = '20000000-0000-0000-0000-000000000003'
                       AND updated_by = '20000000-0000-0000-0000-000000000003'
                    """)).isEqualTo(2L);
            assertThat(scalar(statement, """
                    SELECT coalesce(sum(applied_rows), 0)
                      FROM pg_temp.iam_legacy_identity_backfill_report
                    """)).isEqualTo(4L);
        } finally {
            try (Connection cleanup = postgres.createConnection("");
                 Statement statement = cleanup.createStatement()) {
                statement.execute("DROP TABLE IF EXISTS legacy_actor_fixture");
                inTransaction(cleanup, () -> {
                    statement.executeUpdate("""
                            DELETE FROM iam_legacy_identity_mappings
                             WHERE user_id = '20000000-0000-0000-0000-000000000003'
                            """);
                    statement.executeUpdate("""
                            DELETE FROM iam_user_roles
                             WHERE user_id = '20000000-0000-0000-0000-000000000003'
                            """);
                    statement.executeUpdate("""
                            DELETE FROM iam_users
                             WHERE id = '20000000-0000-0000-0000-000000000003'
                            """);
                });
            }
        }
    }

    private long scalar(Statement statement, String sql) throws SQLException {
        try (ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private String textScalar(Statement statement, String sql) throws SQLException {
        try (ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getString(1);
        }
    }

    private void resetIamUsers(Statement statement) throws SQLException {
        statement.execute("TRUNCATE TABLE iam_users CASCADE");
    }

    private void inTransaction(Connection connection, SqlWork work) throws SQLException {
        boolean originalAutoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try {
            work.run();
            connection.commit();
        } catch (SQLException | RuntimeException error) {
            connection.rollback();
            throw error;
        } finally {
            connection.setAutoCommit(originalAutoCommit);
        }
    }

    private ConcurrentAdminUpdate disableAdmin(
            Connection connection,
            String userId,
            String label,
            CountDownLatch start
    ) {
        try {
            start.await();
            try (PreparedStatement statement = connection.prepareStatement(
                    "UPDATE iam_users SET status = 'DISABLED' WHERE id = ?::uuid"
            )) {
                statement.setString(1, userId);
                statement.executeUpdate();
            }
            return new ConcurrentAdminUpdate(label, true, null);
        } catch (SQLException error) {
            return new ConcurrentAdminUpdate(label, false, error.getMessage());
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            return new ConcurrentAdminUpdate(label, false, "interrupted");
        }
    }

    private record ConcurrentAdminUpdate(String label, boolean succeeded, String errorMessage) {
    }

    private ConcurrentIdentityUpdate assignSharedLoginIdentifier(
            Connection connection,
            String userId,
            String label,
            boolean username,
            CountDownLatch start
    ) {
        String sql = username
                ? "UPDATE iam_users SET username = ?, normalized_username = ? WHERE id = ?::uuid"
                : "UPDATE iam_users SET email = ?, normalized_email = ? WHERE id = ?::uuid";
        try {
            start.await();
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                statement.setString(1, "shared-login@example.test");
                statement.setString(2, "shared-login@example.test");
                statement.setString(3, userId);
                statement.executeUpdate();
            }
            return new ConcurrentIdentityUpdate(label, true, null);
        } catch (SQLException error) {
            return new ConcurrentIdentityUpdate(label, false, error.getMessage());
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            return new ConcurrentIdentityUpdate(label, false, "interrupted");
        }
    }

    private record ConcurrentIdentityUpdate(String label, boolean succeeded, String errorMessage) {
    }

    @FunctionalInterface
    private interface SqlWork {
        void run() throws SQLException;
    }
}
