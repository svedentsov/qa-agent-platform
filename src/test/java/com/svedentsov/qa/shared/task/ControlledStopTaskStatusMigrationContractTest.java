package com.svedentsov.qa.shared.task;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class ControlledStopTaskStatusMigrationContractTest {

    @Test
    void repairRequiresConcordantTaskMessageAndNativeOutcome() throws IOException {
        String migration = resource(
                "/db/migration/V337__Preserve_controlled_stop_async_task_outcome.sql"
        );

        assertThat(migration).contains(
                "task.status = 'FAILED'",
                "task.error_message = 'Agent runtime finished with status CONTROLLED_STOP.'",
                "message.role = 'ASSISTANT'",
                "message.runtime_status = 'CONTROLLED_STOP'",
                "native_run.status = 'CONTROLLED_STOP'",
                "native_run.status <> 'CONTROLLED_STOP'",
                "SET status = 'CONTROLLED_STOP'",
                "error_message = NULL",
                "trajectory.status = 'FAILED'",
                "trajectory.contains_error",
                "task.status = 'COMPLETED'",
                "message.runtime_status = 'COMPLETED'",
                "runtime_planner_repair",
                "trace.event->'details'->'details'->>'repairable'",
                "native_run.status <> 'COMPLETED'",
                "UPDATE agent_runtime_trajectories AS trajectory",
                "SET status = 'COMPLETED'",
                "contains_error = FALSE",
                "'{failureSignals,containsError}'",
                "'{failureFixture}'"
        );
        assertThat(migration).doesNotContain(
                "message.runtime_status = 'PROVIDER_ERROR'",
                "task.status = 'PROVIDER_ERROR'"
        );
    }

    private String resource(String path) throws IOException {
        try (InputStream stream = getClass().getResourceAsStream(path)) {
            assertThat(stream).as("migration resource").isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
