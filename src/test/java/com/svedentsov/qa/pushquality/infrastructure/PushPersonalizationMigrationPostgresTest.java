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
class PushPersonalizationMigrationPostgresTest {

    private static final String PROJECT_ONE =
            "10000000-0000-0000-0000-000000000001";
    private static final String PROJECT_TWO =
            "10000000-0000-0000-0000-000000000002";
    private static final String EVALUATION_ID =
            "20000000-0000-0000-0000-000000000001";

    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("push_personalization_migration")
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
                    CREATE TABLE push_row_evaluations (
                        id UUID PRIMARY KEY,
                        project_id UUID NOT NULL
                            REFERENCES test_case_projects(id) ON DELETE RESTRICT
                    )
                    """);
            statement.execute("""
                    CREATE OR REPLACE FUNCTION
                        reject_pushquality_append_only_mutation()
                    RETURNS trigger
                    LANGUAGE plpgsql
                    AS $$
                    BEGIN
                        RAISE EXCEPTION 'push quality record is append-only'
                            USING ERRCODE = '23514';
                    END
                    $$
                    """);
            statement.execute("""
                    INSERT INTO test_case_projects(id)
                    VALUES ('%s'), ('%s')
                    """.formatted(PROJECT_ONE, PROJECT_TWO));
            statement.execute("""
                    INSERT INTO push_row_evaluations(id, project_id)
                    VALUES ('%s', '%s')
                    """.formatted(EVALUATION_ID, PROJECT_ONE));

            apply(
                    connection,
                    "V494__Create_push_reference_snapshots.sql"
            );
            apply(
                    connection,
                    "V495__Create_push_personalization_online_evaluation.sql"
            );
        }
    }

    @AfterAll
    static void stopPostgres() {
        POSTGRES.stop();
    }

    @Test
    void createsReferenceAndPersonalizationTablesOnPostgres() throws Exception {
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM information_schema.tables
                     WHERE table_schema = 'public'
                       AND table_name IN (
                           'push_reference_snapshots',
                           'push_user_context_snapshots',
                           'push_personalization_actions',
                           'push_personalization_experiments',
                           'push_personalization_experiment_arms',
                           'push_personalization_decisions',
                           'push_personalization_decision_actions',
                           'push_personalization_send_events',
                           'push_personalization_outcomes',
                           'push_personalization_bandit_policies'
                       )
                    """)).isEqualTo(10L);
        }
    }

    @Test
    void rejectsMutationAndCrossProjectEvaluationBinding() throws Exception {
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            statement.execute("""
                    INSERT INTO push_reference_snapshots(
                        id, project_id, version, name, schema_version,
                        effective_from, effective_to, payload_json,
                        payload_hash, created_by
                    ) VALUES (
                        '30000000-0000-0000-0000-000000000001',
                        '%s', 1, 'reference', 'push-reference-snapshot-v1',
                        now(), now() + interval '1 day',
                        '{"schemaVersion":"push-reference-snapshot-v1"}',
                        repeat('a', 64), 'migration-test'
                    )
                    """.formatted(PROJECT_ONE));

            assertThatThrownBy(() -> statement.execute("""
                    UPDATE push_reference_snapshots
                       SET name = 'mutated'
                     WHERE project_id = '%s'
                    """.formatted(PROJECT_ONE)))
                    .isInstanceOf(SQLException.class)
                    .extracting(error -> ((SQLException) error).getSQLState())
                    .isEqualTo("23514");

            assertThatThrownBy(() -> statement.execute("""
                    INSERT INTO push_personalization_actions(
                        id, project_id, action_ref, version,
                        row_evaluation_id, content_hash, schema_version,
                        metadata_json, metadata_hash, created_by
                    ) VALUES (
                        '40000000-0000-0000-0000-000000000001',
                        '%s', 'ACTION_ONE', 1, '%s', repeat('b', 64),
                        'push-personalization-action-v1',
                        '{"schemaVersion":"push-personalization-action-v1"}',
                        repeat('c', 64), 'migration-test'
                    )
                    """.formatted(PROJECT_TWO, EVALUATION_ID)))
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
                     PushPersonalizationMigrationPostgresTest.class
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
}
