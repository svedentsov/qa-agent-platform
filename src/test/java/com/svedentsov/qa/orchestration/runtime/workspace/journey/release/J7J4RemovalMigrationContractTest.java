package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class J7J4RemovalMigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/V873__Remove_j4_from_j7_release_contract.sql");
    private static final Path V878_MIGRATION = Path.of(
        "src/main/resources/db/migration/V878__Align_release_snapshot_binding_to_five_sources.sql");

    @Test
    void v873KeepsHistoryButValidatesOnlyTheFiveCurrentSourcesForNewRows() throws Exception {
        String sql = Files.readString(MIGRATION);

        assertTrue(sql.contains("DROP CONSTRAINT IF EXISTS chk_agent_release_selection_source"));
        assertTrue(sql.contains("DROP CONSTRAINT IF EXISTS chk_agent_j7_release_context_source_runs"));
        assertTrue(sql.contains("DROP CONSTRAINT IF EXISTS chk_agent_j7_release_context_source_route"));
        assertTrue(sql.contains("chk_agent_release_selection_source_v873"));
        assertTrue(sql.contains("chk_agent_j7_release_context_source_runs_v873"));
        assertTrue(sql.contains("chk_agent_j7_release_context_source_route_v873"));
        assertTrue(sql.contains("chk_agent_release_selection_capture_source_v873"));
        assertTrue(sql.contains(") NOT VALID;"));
        assertTrue(sql.contains("'J1_REQUIREMENTS','J2_REGRESSION','J3_DEFECT_RETEST'"));
        assertTrue(sql.contains("'J5_SECURITY','J6_TEST_DATA'"));
        assertTrue(sql.contains("agent_j7_expected_source_route"));
        assertTrue(sql.contains("agent_j7_required_source_artifacts"));
        assertTrue(sql.contains("agent_release_selection_hash"));
        assertTrue(sql.contains("create_agent_j7_release_context_capture"));
        assertTrue(sql.contains("register_agent_release_evidence_selection_v396_unbound"));
        assertTrue(sql.contains("CREATE OR REPLACE FUNCTION register_agent_release_evidence_selection("));
        assertTrue(sql.contains("enforce_agent_release_selection_capture_completeness"));
        assertTrue(sql.contains("<> 5"));
        assertTrue(sql.contains("= 5"));
        assertTrue(sql.contains("five runs"));
        assertTrue(sql.contains("Historical J4"));
        assertFalse(sql.contains("DELETE FROM agent_"));
        assertFalse(sql.contains("UPDATE agent_"));
    }

    @Test
    void v873UsesExplicitFiveSourceFunctionsWithoutJ4ArtifactsOrAFileRecoveryPath() throws Exception {
        String sql = Files.readString(MIGRATION);
        String selectionHash = functionBody(sql, "agent_release_selection_hash");

        assertFalse(sql.contains("j4.browser-artifacts"));
        assertFalse(sql.contains("j4.findings"));
        assertFalse(sql.contains("runtime-artifacts"));
        assertFalse(sql.contains("J4_EXPLORATORY_UI"));
        assertFalse(sql.contains("pg_get_functiondef"));
        assertFalse(sql.contains("regexp_replace"));
        assertTrue(sql.contains("CREATE OR REPLACE FUNCTION register_agent_release_evidence_selection_v396_unbound("));
        assertTrue(sql.contains("CREATE OR REPLACE FUNCTION create_agent_j7_release_context_capture("));
        assertTrue(sql.contains("CREATE OR REPLACE FUNCTION register_agent_release_evidence_selection("));
        assertFalse(sql.contains("chr(0)"));
        assertTrue(selectionHash.contains("agent_runtime_hash_frame_v1("));
        assertTrue(selectionHash.contains("'j7-release-selection-v2'"));
        assertTrue(selectionHash.contains("p_runs::TEXT"));
        assertFalse(selectionHash.contains("chr("));
        assertFalse(selectionHash.contains("string_agg(key || '='"));
    }

    @Test
    void v878PreservesHistoricalSnapshotsAndBindsNewRowsToFiveSources() throws Exception {
        String sql = Files.readString(V878_MIGRATION);

        assertTrue(sql.contains("DROP CONSTRAINT IF EXISTS chk_agent_release_snapshot_binding"));
        assertTrue(sql.contains("ADD CONSTRAINT chk_agent_release_snapshot_binding_v878 CHECK ("));
        assertTrue(sql.contains("snapshot_json::JSONB ->> 'snapshotId' = snapshot_id::TEXT"));
        assertTrue(sql.contains("snapshot_json::JSONB ->> 'snapshotHash' = snapshot_hash"));
        assertTrue(sql.contains("JSONB_ARRAY_LENGTH(snapshot_json::JSONB -> 'issues') = issue_count"));
        assertTrue(sql.contains("JSONB_ARRAY_LENGTH(snapshot_json::JSONB -> 'contradictions') = contradiction_count"));
        assertTrue(sql.contains("JSONB_ARRAY_LENGTH(snapshot_json::JSONB -> 'reads') = 5"));
        assertTrue(sql.contains(") NOT VALID;"));
        assertTrue(sql.contains("Historical J4 snapshots remain readable and unchanged"));
        assertFalse(sql.contains("DELETE FROM"));
        assertFalse(sql.contains("UPDATE "));
        assertFalse(sql.contains("JSONB_ARRAY_LENGTH(snapshot_json::JSONB -> 'reads') = 6"));
    }

    private String functionBody(String sql, String functionName) {
        String signature = "CREATE OR REPLACE FUNCTION " + functionName + "(";
        int start = sql.indexOf(signature);
        assertTrue(start >= 0, () -> "missing " + functionName);
        int end = sql.indexOf("$$;", start);
        assertTrue(end >= 0, () -> "unterminated " + functionName);
        return sql.substring(start, end + 3);
    }
}
