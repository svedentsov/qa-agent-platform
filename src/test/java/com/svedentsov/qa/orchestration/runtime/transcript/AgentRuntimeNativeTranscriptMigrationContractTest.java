package com.svedentsov.qa.orchestration.runtime.transcript;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeNativeTranscriptMigrationContractTest {

    @Test
    void v332DeclaresStrongCoordinatesAppendOnlyRetentionAndSecretDefense() throws IOException {
        String migration = resource("/db/migration/V332__Create_agent_runtime_native_transcript.sql");

        assertThat(migration).contains(
                "CREATE TABLE IF NOT EXISTS agent_runtime_native_runs",
                "CREATE TABLE IF NOT EXISTS agent_runtime_native_events",
                "uq_agent_runtime_native_run_coordinates",
                "fk_agent_runtime_native_event_run",
                "uq_agent_runtime_native_pending_tool_call",
                "uq_agent_runtime_native_observed_tool_call",
                "validate_agent_runtime_native_sequence_checkpoint",
                "DEFERRABLE INITIALLY DEFERRED",
                "reject_agent_runtime_native_event_mutation",
                "active agent runtime native run cannot be deleted",
                "agent_runtime_native_json_has_forbidden_key",
                "storageuri",
                "filepath",
                "ownerid",
                "internalacl",
                "agent_runtime_evidence"
        );
        assertThat(migration).contains("ON DELETE CASCADE");
        assertThat(migration).doesNotContain("DROP TABLE agent_runtime_native");
    }

    @Test
    void v335AtomicallyAndIdempotentlyRepairsOnlyCancelledTaskRuns() throws IOException {
        String migration = resource(
                "/db/migration/V335__Cancel_native_runs_for_cancelled_async_tasks.sql"
        );

        assertThat(migration).contains(
                "WITH cancelled_runs AS (",
                "UPDATE agent_runtime_native_runs AS native_run",
                "FROM async_tasks AS task",
                "task.status = 'CANCELLED'",
                "native_run.status IN ('RUNNING', 'RESUME_PENDING', 'PENDING_APPROVAL')",
                "next_sequence = native_run.next_sequence + 1",
                "status = 'CANCELLED'",
                "failure_code = 'CANCELLED'",
                "terminal_at = now()",
                "lease_owner = NULL",
                "lease_token = NULL",
                "lease_expires_at = NULL",
                "INSERT INTO agent_runtime_native_events",
                "'RUN_TERMINAL'",
                "'TERMINAL'",
                "'CANCELLED'",
                "FROM cancelled_runs AS cancelled_run"
        );
        assertThat(migration).doesNotContain(
                "task.status = 'COMPLETED'",
                "task.status = 'FAILED'"
        );
    }

    @Test
    void v338AllowsPendingApprovalToBecomeControlledStopWithoutWeakeningTerminalImmutability()
            throws IOException {
        String migration = resource(
                "/db/migration/V338__Allow_rejected_approval_terminal_outcome.sql"
        );

        assertThat(migration).contains(
                "CREATE OR REPLACE FUNCTION enforce_agent_runtime_native_run_update()",
                "IF OLD.status NOT IN ('RUNNING', 'RESUME_PENDING', 'PENDING_APPROVAL')",
                "IF OLD.status = 'PENDING_APPROVAL'",
                "'PENDING_APPROVAL', 'RUNNING', 'COMPLETED', 'CONTROLLED_STOP'",
                "terminal agent runtime native run is immutable",
                "NEW.optimistic_version := OLD.optimistic_version + 1",
                "WHERE approval.status = 'REJECTED'",
                "rejected.context_json #>> '{resume,runtimeCorrelation,runId}'",
                "rejected.context_json #>> '{resume,runtimeCorrelation,toolCallId}'",
                "approval_event.event_type = 'OBSERVATION_COMMITTED'",
                "approval_event.outcome_status = 'PENDING_APPROVAL'",
                "FOR UPDATE OF native_run, task",
                "task.session_id = native_run.session_id",
                "SET status = 'CONTROLLED_STOP'",
                "'RUN_TERMINAL'",
                "'repair', 'V338'"
        );
        assertThat(migration).doesNotContain(
                "OLD.status = 'COMPLETED'",
                "OLD.status = 'CONTROLLED_STOP'"
        );
    }

    @Test
    void v339RepairsOnlyFullyObservedExplicitTerminalContractFailures() throws IOException {
        String migration = resource(
                "/db/migration/V339__Repair_terminal_capability_failure_transcripts.sql"
        );

        assertThat(migration).contains(
                "WITH eligible AS MATERIALIZED",
                "task.status = 'CANCELLED'",
                "task.error_message IS NULL",
                "native_run.status IN ('RUNNING', 'RESUME_PENDING')",
                "last_event.event_type = 'OBSERVATION_COMMITTED'",
                "last_event.outcome_status = 'FAILURE'",
                "last_event.failure_code = 'CAPABILITY_FAILURE'",
                "{decision,type}' = 'CALL_AGENT'",
                "{decision,arguments,terminalAnswer}' = 'true'",
                "{decision,arguments,explicitAgentCall}' = 'true'",
                "EXPLICIT_AGENT_CALL_FAILURE",
                "{observation,details,terminalAnswer}' = 'true'",
                "{observation,details,contractValidation}' =",
                "missing_required_fields",
                "{observation,details,controlledObservation}' = 'true'",
                "pending_decision.event_type = 'DECISION_PENDING'",
                "observation.event_type = 'OBSERVATION_COMMITTED'",
                "terminal_event.event_type = 'RUN_TERMINAL'",
                "FOR UPDATE OF native_run, task",
                "SET status = 'FAILED'",
                "next_sequence = native_run.next_sequence + 1",
                "failure_code = 'FAILED'",
                "terminal_at = now()",
                "INSERT INTO agent_runtime_native_events",
                "'RUN_TERMINAL'",
                "'terminal_capability_contract_failure'",
                "'V339'"
        );
        assertThat(migration).doesNotContain(
                "task.status = 'RUNNING'",
                "task.status = 'PENDING_APPROVAL'",
                "last_event.outcome_status = 'SUCCESS'"
        );
    }

    @Test
    void v340BackfillsOnlyDurablyProvenTimeoutTasks() throws IOException {
        String migration = resource(
                "/db/migration/V340__Preserve_timeout_async_task_outcome.sql"
        );

        assertThat(migration).contains(
                "task.status = 'FAILED'",
                "task.error_message = 'Agent runtime finished with status TIMEOUT.'",
                "message.role = 'ASSISTANT'",
                "message.runtime_status = 'TIMEOUT'",
                "native_run.status = 'TIMEOUT'",
                "native_run.status <> 'TIMEOUT'",
                "SET status = 'TIMEOUT'"
        );
        assertThat(migration).doesNotContain(
                "task.error_message LIKE",
                "native_run.status IN",
                "SET status = 'COMPLETED'"
        );
    }

    private static String resource(String path) throws IOException {
        try (InputStream stream = AgentRuntimeNativeTranscriptMigrationContractTest.class.getResourceAsStream(path)) {
            if (stream == null) {
                throw new IllegalStateException("Missing resource " + path);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
