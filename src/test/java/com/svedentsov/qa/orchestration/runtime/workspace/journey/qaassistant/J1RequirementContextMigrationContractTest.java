package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class J1RequirementContextMigrationContractTest {

    @Test
    void migrationCreatesAtomicAppendOnlyServerOwnedCapture() throws Exception {
        String sql = migration();

        assertThat(sql)
                .contains("CREATE TABLE IF NOT EXISTS agent_j1_requirement_context_captures")
                .contains("UNIQUE (workspace_id, requested_by, idempotency_key)")
                .contains("BEFORE UPDATE OR DELETE")
                .contains("create_agent_j1_requirement_context_capture")
                .contains("source.status IN ('APPROVED', 'ACTIVE')")
                .contains("source.project_id = p_project_id")
                .contains("source.approved_at IS NOT NULL")
                .contains("j1-approved-requirement-metadata-v1")
                .contains("jsonb_array_length(approved_metadata->'acceptanceCriteria') NOT BETWEEN 1 AND 256")
                .contains("J1 approved requirement has no normalized acceptance metadata")
                .contains("qa.context.requirement-snapshot")
                .contains("agent_task_workspace_execution_artifacts")
                .contains("agent_task_workspace_step_receipts")
                .contains("agent_task_workspace_evidence_receipts")
                .contains("J1 requirement context idempotency key is bound to different input")
                .contains("RETURN QUERY SELECT existing.capture_id, FALSE")
                .contains("RETURN QUERY SELECT p_capture_id, TRUE")
                .contains("REVOKE ALL ON FUNCTION");

        assertThat(sql)
                .doesNotContain("ON CONFLICT DO UPDATE")
                .doesNotContain("created_by VARCHAR")
                .doesNotContain("p_artifact_hash")
                .doesNotContain("p_receipt_digest")
                .doesNotContain("chr(0)");
    }

    private String migration() throws Exception {
        try (InputStream stream = getClass().getClassLoader().getResourceAsStream(
                "db/migration/V405__Create_j1_requirement_context_capture.sql")) {
            if (stream == null) {
                throw new IllegalStateException("V405 migration is missing");
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
