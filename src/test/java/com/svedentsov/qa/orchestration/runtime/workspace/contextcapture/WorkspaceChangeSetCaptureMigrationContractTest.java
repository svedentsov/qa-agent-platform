package com.svedentsov.qa.orchestration.runtime.workspace.contextcapture;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class WorkspaceChangeSetCaptureMigrationContractTest {

    private static final String PATH =
            "/db/migration/V387__Create_durable_change_set_context_capture.sql";

    @Test
    void v387CreatesAnAuxiliaryDurableCaptureWithoutPrimaryWorkspaceCompletion() throws IOException {
        String sql = resource();

        assertThat(sql)
                .contains("execution_kind IN ('ROUTE', 'CONTEXT_CAPTURE')")
                .contains("CREATE TABLE IF NOT EXISTS agent_task_workspace_change_set_captures")
                .contains("CREATE OR REPLACE FUNCTION start_agent_task_workspace_change_set_capture")
                .contains("CREATE OR REPLACE FUNCTION complete_agent_task_workspace_change_set_capture_step")
                .contains("'workspace-context-capture-task-v1'")
                .contains("'qa.context.capture'")
                .contains("'TASK_WORKER'")
                .doesNotContain("UPDATE agent_task_workspaces")
                .doesNotContain("INSERT INTO agent_task_workspace_completion_outbox");
    }

    @Test
    void v387BindsExactArtifactAndCreatesContextEvidenceInsideCompletionTransaction() throws IOException {
        String sql = resource();
        int receipt = sql.indexOf("INSERT INTO agent_task_workspace_step_receipts(");
        int evidence = sql.indexOf("FROM accept_workspace_execution_evidence(", receipt);
        int terminalRun = sql.indexOf("'CONTEXT_CAPTURE_RUN_' || v_outcome", evidence);

        assertThat(sql)
                .contains("evidence_kind IN ('CONTEXT', 'CHECK', 'FINDING', 'DEFECT', 'RETEST_RUN')")
                .contains("artifact_record.artifact_type <> 'qa.context.change-set'")
                .contains("workspace_change_set_capture_evidence_hash(")
                .contains("capture_record.request_hash <> v_input_hash")
                .contains("jsonb_object_keys(receipt)) <> 22")
                .contains("task_record.claim_version <> v_fencing_token")
                .contains("lease_record.fencing_token <> v_fencing_token")
                .contains("evidence.evidence_kind = 'CONTEXT'");
        assertThat(receipt).isGreaterThanOrEqualTo(0);
        assertThat(evidence).isGreaterThan(receipt);
        assertThat(terminalRun).isGreaterThan(evidence);
    }

    @Test
    void v387DerivesRepositoryAndTaskScopeOnTheServer() throws IOException {
        assertThat(resource())
                .contains("REPLACE(BTRIM(workspace_record.repo_root), E'\\\\', '/')")
                .contains("board_record.tenant_id IS DISTINCT FROM BTRIM(p_tenant_id)")
                .contains("run_record.created_by <> capture_record.requested_by")
                .contains("'scope', jsonb_build_object(")
                .contains("'requestedBy', BTRIM(p_requested_by)");
    }

    @Test
    void v387RecoversOnlyExpiredExactlyFencedCaptureTasksWithoutBroadTaskReclaim() throws IOException {
        assertThat(resource())
                .contains("recover_stale_agent_task_workspace_change_set_captures")
                .contains("run.execution_kind = 'CONTEXT_CAPTURE'")
                .contains("lease.fencing_token = task.claim_version")
                .contains("lease.expires_at <= database_now")
                .contains("FOR UPDATE OF task, lease SKIP LOCKED")
                .contains("'CONTEXT_CAPTURE_REQUEUED'")
                .doesNotContain("reclaim_expired_agent_runtime_task_leases");
    }

    private String resource() throws IOException {
        try (var input = getClass().getResourceAsStream(PATH)) {
            if (input == null) {
                throw new IOException("Missing migration " + PATH);
            }
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
