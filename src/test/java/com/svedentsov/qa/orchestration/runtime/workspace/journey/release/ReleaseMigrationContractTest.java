package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReleaseMigrationContractTest {

    @Test
    void migrationKeepsSnapshotDecisionReviewAndExceptionSeparateAndImmutable() throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/V370__Create_release_gate_journey.sql"));

        assertTrue(sql.contains("agent_release_evidence_snapshots"));
        assertTrue(sql.contains("agent_release_gate_decisions"));
        assertTrue(sql.contains("agent_release_gate_reviews"));
        assertTrue(sql.contains("agent_release_gate_exceptions"));
        assertTrue(sql.contains("append_agent_release_gate_assessment"));
        assertTrue(sql.contains("append_agent_release_gate_review"));
        assertTrue(sql.contains("append_agent_release_gate_exception"));
        assertTrue(sql.contains("reject_agent_release_gate_mutation"));
        assertTrue(sql.contains("GO"));
        assertTrue(sql.contains("NO_GO"));
        assertTrue(sql.contains("CONDITIONAL"));
        assertTrue(sql.contains("NOT_EVALUATED"));
        assertTrue(sql.contains("original_outcome = 'NO_GO'"));
        assertTrue(sql.contains("INTERVAL '72 hours'"));
        assertTrue(sql.contains("J1_REQUIREMENTS"));
        assertTrue(sql.contains("J6_TEST_DATA"));
        assertFalse(sql.contains("UPDATE agent_release_gate_decisions"));
    }
}
