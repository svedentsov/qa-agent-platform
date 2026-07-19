package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class J3JourneyPauseMigrationContractTest {

    @Test
    void v397CreatesThreeImmutableServerOwnedHumanBoundaries() throws Exception {
        String sql = Files.readString(Path.of(
                "src/main/resources/db/migration/V397__Create_j3_durable_human_pauses.sql"));

        assertTrue(sql.contains("agent_j3_journey_pauses"));
        assertTrue(sql.contains("agent_j3_journey_pause_decisions"));
        assertTrue(sql.contains("agent_j3_protected_text_artifacts"));
        assertTrue(sql.contains("agent_j3_selected_run_handles"));
        assertTrue(sql.contains("register_j3_journey_pause"));
        assertTrue(sql.contains("wait_j3_journey_pause"));
        assertTrue(sql.contains("decide_j3_journey_pause"));
        assertTrue(sql.contains("create_j3_selected_run_handle"));
        assertTrue(sql.contains("phase IN ('REPRODUCTION', 'DEFECT_DRAFT', 'RETEST')"));
        assertTrue(sql.contains("J3 defect draft requires another authenticated user"));
        assertTrue(sql.contains("J3 reproduction must be a later failed run of the original commit"));
        assertTrue(sql.contains("J3 retest must pass on a different fix commit"));
        assertTrue(sql.contains("app.j3_approval_transition_task"));
        assertTrue(sql.contains("REVOKE INSERT, UPDATE, DELETE, TRUNCATE"));
        assertFalse(sql.toLowerCase().contains("synthetic success"));
        assertFalse(sql.contains("trusted := TRUE"));
    }
}
