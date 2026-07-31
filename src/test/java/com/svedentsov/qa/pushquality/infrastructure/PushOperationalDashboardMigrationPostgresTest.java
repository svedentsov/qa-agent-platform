package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("push-quality-postgres")
class PushOperationalDashboardMigrationPostgresTest {

    private static final String PROJECT_ID =
            "10000000-0000-0000-0000-000000000001";

    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("push_operational_dashboard_migration")
                    .withUsername("qa")
                    .withPassword("qa");

    @BeforeAll
    static void migrate() throws Exception {
        POSTGRES.start();
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
            statement.execute("""
                    CREATE TABLE test_case_projects (
                        id UUID PRIMARY KEY
                    )
                    """);
            statement.execute("""
                    INSERT INTO test_case_projects(id)
                    VALUES ('%s')
                    """.formatted(PROJECT_ID));
            apply(
                    connection,
                    "V493__Create_push_project_operational_observations.sql"
            );
        }
    }

    @AfterAll
    static void stopPostgres() {
        POSTGRES.stop();
    }

    @Test
    void createsPrivacyMinimalAppendOnlyObservationContract()
            throws Exception {
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            statement.execute("""
                    INSERT INTO push_project_operational_observations(
                        id, project_id, kind, status, category,
                        duration_millis, occurred_at, expires_at
                    ) VALUES (
                        '20000000-0000-0000-0000-000000000001',
                        '%s', 'DASHBOARD_QUERY', 'SUCCESS',
                        'PROJECT_DASHBOARD', 15, now(),
                        now() + interval '1 day'
                    )
                    """.formatted(PROJECT_ID));

            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM push_project_operational_observations
                    """)).isEqualTo(1L);
            assertThat(booleanScalar(statement, """
                    SELECT has_table_privilege(
                               'qa_runtime',
                               'push_project_operational_observations',
                               'SELECT'
                           )
                       AND has_table_privilege(
                               'qa_runtime',
                               'push_project_operational_observations',
                               'INSERT'
                           )
                       AND has_table_privilege(
                               'qa_runtime',
                               'push_project_operational_observations',
                               'DELETE'
                           )
                       AND NOT has_table_privilege(
                               'qa_runtime',
                               'push_project_operational_observations',
                               'UPDATE'
                           )
                    """)).isTrue();

            assertThatThrownBy(() -> statement.execute("""
                    UPDATE push_project_operational_observations
                       SET category = 'MUTATED'
                     WHERE project_id = '%s'
                    """.formatted(PROJECT_ID)))
                    .isInstanceOf(SQLException.class)
                    .extracting(error -> ((SQLException) error).getSQLState())
                    .isEqualTo("55000");
        }
    }

    @Test
    void rejectsInvalidShapeAndForeignProjectBinding() throws Exception {
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            assertThatThrownBy(() -> statement.execute("""
                    INSERT INTO push_project_operational_observations(
                        id, project_id, kind, category,
                        occurred_at, expires_at
                    ) VALUES (
                        '20000000-0000-0000-0000-000000000002',
                        '%s', 'DASHBOARD_QUERY', 'PROJECT_DASHBOARD',
                        now(), now() + interval '1 day'
                    )
                    """.formatted(PROJECT_ID)))
                    .isInstanceOf(SQLException.class)
                    .extracting(error -> ((SQLException) error).getSQLState())
                    .isEqualTo("23514");

            assertThatThrownBy(() -> statement.execute("""
                    INSERT INTO push_project_operational_observations(
                        id, project_id, kind, category,
                        occurred_at, expires_at
                    ) VALUES (
                        '20000000-0000-0000-0000-000000000003',
                        '10000000-0000-0000-0000-000000000099',
                        'DASHBOARD_CACHE', 'HIT',
                        now(), now() + interval '1 day'
                    )
                    """))
                    .isInstanceOf(SQLException.class)
                    .extracting(error -> ((SQLException) error).getSQLState())
                    .isEqualTo("23503");
        }
    }

    private static Connection connection() throws SQLException {
        return DriverManager.getConnection(
                POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(),
                POSTGRES.getPassword()
        );
    }

    private static void apply(Connection connection, String migration)
            throws Exception {
        try (InputStream stream =
                     PushOperationalDashboardMigrationPostgresTest.class
                             .getResourceAsStream(
                                     "/db/migration/" + migration
                             )) {
            if (stream == null) {
                throw new IllegalStateException(
                        "Migration not found: " + migration
                );
            }
            try (Statement statement = connection.createStatement()) {
                statement.execute(
                        new String(
                                stream.readAllBytes(),
                                StandardCharsets.UTF_8
                        )
                );
            }
        }
    }

    private static long scalar(Statement statement, String sql)
            throws SQLException {
        try (ResultSet result = statement.executeQuery(sql)) {
            result.next();
            return result.getLong(1);
        }
    }

    private static boolean booleanScalar(Statement statement, String sql)
            throws SQLException {
        try (ResultSet result = statement.executeQuery(sql)) {
            result.next();
            return result.getBoolean(1);
        }
    }
}
