package com.svedentsov.qa.orchestration.runtime.improvement.canary;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CanaryMigrationContractTest {

    @Test
    void migrationContainsAllFiveSafetyGuarantees() throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/V373__Create_reviewed_canary_governance.sql"));

        assertTrue(sql.contains("HUMAN_APPROVAL_VERIFIED"));
        assertTrue(sql.contains("bucket_end_exclusive - bucket_start_inclusive BETWEEN 1 AND 1000"));
        assertTrue(sql.contains("ROLLBACK_REQUESTED"));
        assertTrue(sql.contains("previous_event_hash"));
        assertTrue(sql.contains("agent_improvement_canary_emergency_stops"));
        assertTrue(sql.contains("reject_agent_improvement_canary_mutation"));
        assertTrue(sql.contains("BEFORE UPDATE"));
        assertTrue(sql.contains("BEFORE DELETE"));
        assertFalse(sql.contains("UPDATE agent_improvement_canary_plans"));
        assertFalse(sql.contains("DELETE FROM agent_improvement_canary_journal"));
    }
}
