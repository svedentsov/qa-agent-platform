package com.svedentsov.qa.orchestration.runtime.workspace.execution;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class WorkspaceExecutionMigrationContractTest {

    @Test
    void v359DefinesAppendOnlyFencedDependencyAwareExecutionAndRecoveryQueues() throws IOException {
        String path = "/db/migration/V359__Create_durable_workspace_execution.sql";
        String sql;
        try (var stream = getClass().getResourceAsStream(path)) {
            assertThat(stream).as(path).isNotNull();
            sql = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }

        assertThat(sql)
                .contains("CREATE TABLE IF NOT EXISTS agent_task_workspace_runs")
                .contains("CREATE TABLE IF NOT EXISTS agent_task_workspace_run_steps")
                .contains("CREATE TABLE IF NOT EXISTS agent_task_workspace_run_step_dependencies")
                .contains("CREATE TABLE IF NOT EXISTS agent_task_workspace_execution_artifacts")
                .contains("CREATE TABLE IF NOT EXISTS agent_task_workspace_step_receipts")
                .contains("CREATE TABLE IF NOT EXISTS agent_task_workspace_step_events")
                .contains("CREATE TABLE IF NOT EXISTS agent_task_workspace_completion_outbox")
                .contains("CREATE TABLE IF NOT EXISTS agent_task_workspace_completion_inbox")
                .contains("reject_agent_task_workspace_execution_mutation")
                .contains("start_agent_task_workspace_run")
                .contains("status <> 'READY'")
                .contains("route_integrity_status <> 'VERIFIED'")
                .contains("route_status NOT IN ('RECOMMENDED', 'FROZEN')")
                .contains("route_status = 'RUNNING'")
                .contains("route_snapshot_hash")
                .contains("runtime_profile_hash")
                .contains("runtime_profile_status <> 'FROZEN'")
                .contains("Workspace frozen runtime profile forbids a plan step")
                .contains("P4201")
                .contains("P4202")
                .contains("STEP_BLOCKED")
                .contains("complete_agent_task_workspace_step")
                .contains("lease_record.fencing_token <> v_fencing_token")
                .contains("lease_record.expires_at <= database_now")
                .contains("Workspace receipt artifact is absent or differs from the durable artifact store")
                .contains("task_record.input_payload::JSONB->'input' IS DISTINCT FROM step_record.input_payload_json::JSONB")
                .contains("required_dependency")
                .contains("STEP_SKIPPED")
                .contains("heartbeat_agent_task_workspace_step")
                .contains("FOR UPDATE SKIP LOCKED")
                .contains("promote_agent_task_workspace_completion_outbox")
                .contains("claim_agent_task_workspace_completion_inbox")
                .contains("'CANCELLED', 'TIMED_OUT', 'SKIPPED'")
                .doesNotContain("AgentRuntimeResult")
                .doesNotContain("ON CONFLICT DO UPDATE");
    }

    @Test
    void v386ReplacesTheCompletionFunctionWithStrictTerminalOutcomePriority() throws IOException {
        String path = "/db/migration/V386__Correct_durable_workspace_terminal_outcome_priority.sql";
        String sql;
        try (var stream = getClass().getResourceAsStream(path)) {
            assertThat(stream).as(path).isNotNull();
            sql = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }

        int failed = sql.indexOf("event.step_status = 'FAILED'");
        int timedOut = sql.indexOf("event.step_status = 'TIMED_OUT'");
        int cancelled = sql.indexOf("event.step_status = 'CANCELLED'");
        int skipped = sql.indexOf("event.step_status = 'SKIPPED'");
        int succeeded = sql.indexOf("ELSE 'SUCCEEDED'");

        assertThat(sql)
                .contains("CREATE OR REPLACE FUNCTION complete_agent_task_workspace_step(")
                .contains("'RUN_' || v_run_status, v_run_status")
                .contains("'status', v_run_status")
                .contains("v_opened_task_ids, v_run_status, v_outbox_event_id")
                .doesNotContain("WHEN NOT EXISTS (\n                SELECT 1 FROM agent_task_workspace_step_events event\n                WHERE event.run_id = v_run_id AND event.step_status = 'SUCCEEDED'");
        assertThat(failed).isGreaterThanOrEqualTo(0);
        assertThat(timedOut).isGreaterThan(failed);
        assertThat(cancelled).isGreaterThan(timedOut);
        assertThat(skipped).isGreaterThan(cancelled);
        assertThat(succeeded).isGreaterThan(skipped);
    }
}
