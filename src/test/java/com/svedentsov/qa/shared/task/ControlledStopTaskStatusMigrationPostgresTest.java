package com.svedentsov.qa.shared.task;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers(disabledWithoutDocker = true)
class ControlledStopTaskStatusMigrationPostgresTest {

    private static final String LEGACY_DIAGNOSTIC =
            "Agent runtime finished with status CONTROLLED_STOP.";

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("controlled_stop_task_status")
            .withUsername("qa")
            .withPassword("qa");

    @BeforeAll
    static void createSchema() throws SQLException {
        try (Connection connection = connection(); Statement statement = connection.createStatement()) {
            statement.execute("""
                    CREATE TABLE async_tasks(
                        id UUID PRIMARY KEY,
                        status VARCHAR(50) NOT NULL,
                        error_message TEXT,
                        updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
                    )
                    """);
            statement.execute("""
                    CREATE TABLE chat_messages(
                        id UUID PRIMARY KEY,
                        task_id UUID,
                        role VARCHAR(50) NOT NULL,
                        runtime_status VARCHAR(50)
                    )
                    """);
            statement.execute("""
                    CREATE TABLE agent_runtime_native_runs(
                        run_id UUID PRIMARY KEY,
                        task_id UUID NOT NULL,
                        status VARCHAR(50) NOT NULL
                    )
                    """);
            statement.execute("""
                    CREATE TABLE agent_runtime_trajectories(
                        id UUID PRIMARY KEY,
                        task_id UUID NOT NULL,
                        assistant_message_id UUID NOT NULL,
                        status VARCHAR(50) NOT NULL,
                        contains_error BOOLEAN NOT NULL,
                        trace_json JSONB NOT NULL,
                        replay_fixture_json JSONB NOT NULL,
                        eval_summary_json JSONB NOT NULL
                    )
                    """);
        }
    }

    @BeforeEach
    void clearTables() throws SQLException {
        try (Connection connection = connection(); Statement statement = connection.createStatement()) {
            statement.execute("""
                    TRUNCATE agent_runtime_trajectories, agent_runtime_native_runs,
                             chat_messages, async_tasks
                    """);
        }
    }

    @Test
    void repairsOnlyFullyCorroboratedLegacyControlledStopAndIsIdempotent() throws Exception {
        UUID exact = UUID.randomUUID();
        UUID wrongDiagnostic = UUID.randomUUID();
        UUID mixedNativeOutcomes = UUID.randomUUID();
        UUID providerFailure = UUID.randomUUID();
        UUID repairedTrajectoryTask = UUID.randomUUID();
        UUID repairedTrajectory = UUID.randomUUID();
        UUID realFailureTrajectoryTask = UUID.randomUUID();
        UUID realFailureTrajectory = UUID.randomUUID();

        try (Connection connection = connection()) {
            insertTask(connection, exact, "FAILED", LEGACY_DIAGNOSTIC);
            insertMessage(connection, exact, "CONTROLLED_STOP");
            insertNativeRun(connection, exact, "CONTROLLED_STOP");

            insertTask(connection, wrongDiagnostic, "FAILED", "real operational failure");
            insertMessage(connection, wrongDiagnostic, "CONTROLLED_STOP");
            insertNativeRun(connection, wrongDiagnostic, "CONTROLLED_STOP");

            insertTask(connection, mixedNativeOutcomes, "FAILED", LEGACY_DIAGNOSTIC);
            insertMessage(connection, mixedNativeOutcomes, "CONTROLLED_STOP");
            insertNativeRun(connection, mixedNativeOutcomes, "CONTROLLED_STOP");
            insertNativeRun(connection, mixedNativeOutcomes, "FAILED");

            insertTask(connection, providerFailure, "FAILED", LEGACY_DIAGNOSTIC);
            insertMessage(connection, providerFailure, "PROVIDER_ERROR");
            insertNativeRun(connection, providerFailure, "PROVIDER_ERROR");

            insertTask(connection, repairedTrajectoryTask, "COMPLETED", null);
            UUID repairedAssistant = insertMessage(connection, repairedTrajectoryTask, "COMPLETED");
            insertNativeRun(connection, repairedTrajectoryTask, "COMPLETED");
            insertTrajectory(connection, repairedTrajectory, repairedTrajectoryTask, repairedAssistant, true);

            insertTask(connection, realFailureTrajectoryTask, "COMPLETED", null);
            UUID failedAssistant = insertMessage(connection, realFailureTrajectoryTask, "COMPLETED");
            insertNativeRun(connection, realFailureTrajectoryTask, "COMPLETED");
            insertTrajectory(connection, realFailureTrajectory, realFailureTrajectoryTask, failedAssistant, false);

            applyMigration(connection);
            applyMigration(connection);

            assertThat(task(connection, exact))
                    .isEqualTo(new TaskRow("CONTROLLED_STOP", null));
            assertThat(task(connection, wrongDiagnostic))
                    .isEqualTo(new TaskRow("FAILED", "real operational failure"));
            assertThat(task(connection, mixedNativeOutcomes))
                    .isEqualTo(new TaskRow("FAILED", LEGACY_DIAGNOSTIC));
            assertThat(task(connection, providerFailure))
                    .isEqualTo(new TaskRow("FAILED", LEGACY_DIAGNOSTIC));
            assertThat(trajectory(connection, repairedTrajectory))
                    .isEqualTo(new TrajectoryRow(
                            "COMPLETED",
                            false,
                            "COMPLETED",
                            "COMPLETED",
                            "successful-turn",
                            false,
                            "COMPLETED",
                            "successful-turn",
                            "COMPLETED",
                            false,
                            "successful-turn",
                            false
                    ));
            assertThat(trajectory(connection, realFailureTrajectory))
                    .isEqualTo(new TrajectoryRow(
                            "FAILED",
                            true,
                            "FAILED",
                            "FAILED",
                            "failed-turn",
                            true,
                            "FAILED",
                            "failed-turn",
                            "FAILED",
                            true,
                            "failed-turn",
                            true
                    ));
        }
    }

    private static void insertTask(Connection connection, UUID taskId, String status, String error) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO async_tasks(id, status, error_message) VALUES (?, ?, ?)"
        )) {
            statement.setObject(1, taskId);
            statement.setString(2, status);
            statement.setString(3, error);
            statement.executeUpdate();
        }
    }

    private static UUID insertMessage(Connection connection, UUID taskId, String runtimeStatus) throws SQLException {
        UUID messageId = UUID.randomUUID();
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO chat_messages(id, task_id, role, runtime_status) VALUES (?, ?, 'ASSISTANT', ?)"
        )) {
            statement.setObject(1, messageId);
            statement.setObject(2, taskId);
            statement.setString(3, runtimeStatus);
            statement.executeUpdate();
        }
        return messageId;
    }

    private static void insertNativeRun(Connection connection, UUID taskId, String status) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO agent_runtime_native_runs(run_id, task_id, status) VALUES (?, ?, ?)"
        )) {
            statement.setObject(1, UUID.randomUUID());
            statement.setObject(2, taskId);
            statement.setString(3, status);
            statement.executeUpdate();
        }
    }

    private static TaskRow task(Connection connection, UUID taskId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT status, error_message FROM async_tasks WHERE id = ?"
        )) {
            statement.setObject(1, taskId);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return new TaskRow(result.getString("status"), result.getString("error_message"));
            }
        }
    }

    private static void insertTrajectory(
            Connection connection,
            UUID trajectoryId,
            UUID taskId,
            UUID assistantMessageId,
            boolean repairOnly
    ) throws SQLException {
        String failureEvent = repairOnly
                ? """
                  {"event":"agent_runtime_observation","details":{"capabilityName":"RUNTIME_PLANNER_REPAIR","status":"FAILURE","details":{"repairable":true}}}
                  """
                : """
                  {"event":"agent_runtime_observation","details":{"capabilityName":"RUNTIME_PLANNER_REPAIR","status":"FAILURE","details":{"repairable":true}}},
                  {"event":"agent_runtime_observation","details":{"capabilityName":"source_search","status":"FAILURE","errorCode":"SOURCE_SEARCH_FAILED"}}
                  """;
        String trace = "[" + failureEvent.strip() + ","
                + "{\"event\":\"agent_runtime_final_answer\",\"details\":{\"runtimeStatus\":\"COMPLETED\"}}]";
        String replay = """
                {
                  "status":"FAILED",
                  "expectedStatus":"FAILED",
                  "fixtureType":"failed-turn",
                  "failureSignals":{"containsError":true},
                  "regressionAssertions":[
                    {"type":"status","expected":"FAILED"},
                    {"type":"fixtureType","expected":"failed-turn"}
                  ]
                }
                """;
        String eval = """
                {
                  "status":"FAILED",
                  "containsError":true,
                  "fixtureType":"failed-turn",
                  "failureFixture":true
                }
                """;
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_runtime_trajectories(
                    id, task_id, assistant_message_id, status, contains_error,
                    trace_json, replay_fixture_json, eval_summary_json
                ) VALUES (?, ?, ?, 'FAILED', TRUE, CAST(? AS JSONB), CAST(? AS JSONB), CAST(? AS JSONB))
                """)) {
            statement.setObject(1, trajectoryId);
            statement.setObject(2, taskId);
            statement.setObject(3, assistantMessageId);
            statement.setString(4, trace);
            statement.setString(5, replay);
            statement.setString(6, eval);
            statement.executeUpdate();
        }
    }

    private static TrajectoryRow trajectory(Connection connection, UUID trajectoryId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT status,
                       contains_error,
                       replay_fixture_json->>'status' AS replay_status,
                       replay_fixture_json->>'expectedStatus' AS expected_status,
                       replay_fixture_json->>'fixtureType' AS replay_fixture_type,
                       (replay_fixture_json->'failureSignals'->>'containsError')::boolean AS replay_contains_error,
                       replay_fixture_json->'regressionAssertions'->0->>'expected' AS status_assertion,
                       replay_fixture_json->'regressionAssertions'->1->>'expected' AS fixture_assertion,
                       eval_summary_json->>'status' AS eval_status,
                       (eval_summary_json->>'containsError')::boolean AS eval_contains_error,
                       eval_summary_json->>'fixtureType' AS eval_fixture_type,
                       (eval_summary_json->>'failureFixture')::boolean AS failure_fixture
                FROM agent_runtime_trajectories
                WHERE id = ?
                """)) {
            statement.setObject(1, trajectoryId);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return new TrajectoryRow(
                        result.getString("status"),
                        result.getBoolean("contains_error"),
                        result.getString("replay_status"),
                        result.getString("expected_status"),
                        result.getString("replay_fixture_type"),
                        result.getBoolean("replay_contains_error"),
                        result.getString("status_assertion"),
                        result.getString("fixture_assertion"),
                        result.getString("eval_status"),
                        result.getBoolean("eval_contains_error"),
                        result.getString("eval_fixture_type"),
                        result.getBoolean("failure_fixture")
                );
            }
        }
    }

    private static void applyMigration(Connection connection) throws IOException, SQLException {
        try (InputStream stream = ControlledStopTaskStatusMigrationPostgresTest.class.getResourceAsStream(
                "/db/migration/V337__Preserve_controlled_stop_async_task_outcome.sql"
        )) {
            assertThat(stream).as("migration resource").isNotNull();
            String sql = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            try (Statement statement = connection.createStatement()) {
                statement.execute(sql);
            }
        }
    }

    private static Connection connection() throws SQLException {
        return DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    private record TaskRow(String status, String errorMessage) {
    }

    private record TrajectoryRow(
            String status,
            boolean containsError,
            String replayStatus,
            String expectedStatus,
            String replayFixtureType,
            boolean replayContainsError,
            String statusAssertion,
            String fixtureAssertion,
            String evalStatus,
            boolean evalContainsError,
            String evalFixtureType,
            boolean failureFixture
    ) {
    }
}
