package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class J7ReleaseContextMigrationContractTest {

    private final Path migration = Path.of(
            "src/main/resources/db/migration/V402__Create_j7_release_context_capture.sql");

    @Test
    void v402CreatesTwoAppendOnlyServerContextsFromSixExactSuccessfulRuns() throws Exception {
        String sql = Files.readString(migration);

        assertTrue(sql.contains("agent_j7_release_context_captures"));
        assertTrue(sql.contains("agent_j7_release_context_source_runs"));
        assertTrue(sql.contains("reject_agent_task_workspace_execution_mutation"));
        assertTrue(sql.contains("agent_j7_source_run_is_eligible"));
        assertTrue(sql.contains("terminal.run_status = 'SUCCEEDED'"));
        assertTrue(sql.contains("receipt_digest <> encode(digest"));
        assertTrue(sql.contains("content_hash <> encode(digest"));
        assertTrue(sql.contains("jsonb_array_length(receipt_claims)"));
        assertTrue(sql.contains("COUNT(DISTINCT value)"));
        assertTrue(sql.contains("J1_REQUIREMENTS_TO_TESTS"));
        assertTrue(sql.contains("J2_IMPACT_REGRESSION"));
        assertTrue(sql.contains("J3_FAILURE_TRIAGE"));
        assertTrue(sql.contains("J4_EXPLORATORY_UI"));
        assertTrue(sql.contains("J5_SECURITY_REVIEW"));
        assertTrue(sql.contains("J6_TEST_DATA"));
        assertTrue(sql.contains("'qa.context.release-candidate'"));
        assertTrue(sql.contains("'qa.context.quality-evidence'"));
        assertTrue(sql.contains("'CONTEXT', 'EXECUTION_RECEIPT', 'VERIFIED', 'PASSED'"));
        assertFalse(sql.toLowerCase().contains("synthetic success"));
    }

    @Test
    void sourceRevisionComesOnlyFromTheVerifiedSelectedJ2ChangeSet() throws Exception {
        String sql = Files.readString(migration);
        String signature = sql.substring(
                sql.indexOf("CREATE OR REPLACE FUNCTION create_agent_j7_release_context_capture("),
                sql.indexOf(")\nRETURNS TABLE(capture_id UUID)",
                        sql.indexOf("CREATE OR REPLACE FUNCTION create_agent_j7_release_context_capture(")));

        assertFalse(signature.contains("p_source_revision"));
        assertTrue(sql.contains("agent_j7_verified_j2_source_revision"));
        assertTrue(sql.contains("reference ->> 'kind' = 'CHANGE_SET'"));
        assertTrue(sql.contains("'qa.context.change-set'"));
        assertTrue(sql.contains("workspace_change_set_capture_evidence_hash"));
        assertTrue(sql.contains("RETURN LOWER(change_payload ->> 'headCommit')"));
        assertTrue(sql.contains("source_revision := agent_j7_verified_j2_source_revision"));
    }

    @Test
    void v402DoesNotWeakenTheSharedApprovalTransitionGuard() throws Exception {
        String sql = Files.readString(migration);

        assertFalse(sql.contains("CREATE OR REPLACE FUNCTION guard_agent_runtime_task_status_transition"));
        assertFalse(sql.contains("DROP TRIGGER IF EXISTS trg_agent_runtime_task_status_transition"));
        assertFalse(sql.contains("UPDATE agent_runtime_tasks SET status = 'QUEUED'"));
    }
}
