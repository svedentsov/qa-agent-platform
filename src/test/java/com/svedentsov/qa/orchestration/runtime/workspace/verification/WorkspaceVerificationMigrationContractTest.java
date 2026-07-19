package com.svedentsov.qa.orchestration.runtime.workspace.verification;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class WorkspaceVerificationMigrationContractTest {

    @Test
    void v362DefinesFailClosedEvidenceAndRetestStateMachines() throws IOException {
        String path = "/db/migration/V362__Create_workspace_verification_state_machines.sql";
        String sql;
        try (var stream = getClass().getResourceAsStream(path)) {
            assertThat(stream).as(path).isNotNull();
            sql = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }

        assertThat(sql)
            .contains("CREATE TABLE IF NOT EXISTS agent_task_workspace_evidence_receipts")
            .contains("CREATE TABLE IF NOT EXISTS agent_task_workspace_findings")
            .contains("CREATE TABLE IF NOT EXISTS agent_task_workspace_retest_runs")
            .contains("CREATE TABLE IF NOT EXISTS agent_task_workspace_verification_events")
            .contains("origin = 'EXECUTION_RECEIPT'")
            .contains("integrity = 'VERIFIED'")
            .contains("MANUAL_NOTE")
            .contains("MANUAL_OBSERVATION")
            .contains("MANUAL_UNVERIFIED")
            .contains("SET status = 'UNKNOWN'")
            .contains("THEN 'RETEST_UNKNOWN'")
            .contains("source_run_id <> execution_run_id")
            .contains("protect_workspace_defect_original_evidence")
            .contains("protect_workspace_manual_evidence_provenance")
            .contains("Manual check cannot be converted to execution evidence")
            .contains("Manual finding cannot be converted to execution evidence")
            .contains("workspace_verification_transition_allowed")
            .contains("workspace_defect_transition_allowed")
            .contains("claim_version <> source_receipt.fencing_token")
            .contains("agent_runtime_task_leases")
            .contains("version = version + 1")
            .contains("USING ERRCODE = '40001'")
            .contains("append_workspace_verification_event")
            .contains("DEFECT_CLOSED_AFTER_VERIFIED_RETEST")
            .contains("evidence.verified_at <= original_evidence.verified_at")
            .doesNotContain("ON CONFLICT DO UPDATE");
    }
}
