package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class J7SelectionCaptureBindingMigrationContractTest {

    private final Path migration = Path.of(
        "src/main/resources/db/migration/V407__Bind_j7_selection_to_release_context_capture.sql");

    @Test
    void v407RequiresOneExactV402CaptureAndAllSixCapturedRunHashes() throws Exception {
        String sql = Files.readString(migration);

        assertTrue(sql.contains("agent_release_evidence_selection_capture_bindings"));
        assertTrue(sql.contains("agent_release_evidence_selection_capture_runs"));
        assertTrue(sql.contains("fk_agent_release_selection_capture_exact_selection"));
        assertTrue(sql.contains("fk_agent_release_selection_capture_exact_capture"));
        assertTrue(sql.contains("fk_agent_release_selection_capture_run_selected"));
        assertTrue(sql.contains("fk_agent_release_selection_capture_run_captured"));
        assertTrue(sql.contains("capture.source_runs_json = p_runs"));
        assertTrue(sql.contains("agent_j7_verified_j2_source_revision"));
        assertTrue(sql.contains("agent_j7_source_run_receipt_set_hash"));
        assertTrue(sql.contains("agent_j7_source_run_is_eligible"));
        assertTrue(sql.contains("inserted_run_count <> 6"));
    }

    @Test
    void v407RejectsLegacyReplayAndIncompleteDirectWritesWithoutRewritingHistory()
        throws Exception {
        String sql = Files.readString(migration);

        assertTrue(sql.contains("register_agent_release_evidence_selection_v396_unbound"));
        assertTrue(sql.contains("REVOKE ALL ON FUNCTION"));
        assertTrue(sql.contains("legacy or conflicting selection has no exact V402 binding"));
        assertTrue(sql.contains("DEFERRABLE INITIALLY DEFERRED"));
        assertTrue(sql.contains("cannot commit without one exact V402 capture and six runs"));
        assertTrue(sql.contains("reject_agent_release_gate_mutation"));
        assertFalse(sql.contains("UPDATE agent_release_evidence_selections"));
        assertFalse(sql.contains("DELETE FROM agent_release_evidence_selections"));
        assertFalse(sql.contains("J7_EXACT_SOURCE_REVISION_PROVEN"));
    }
}

