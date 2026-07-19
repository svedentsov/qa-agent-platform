package com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExploratoryMigrationContractTest {

    @Test
    void migrationKeepsThePlanTraceFindingsAndHumanReviewImmutable() throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/V367__Create_exploratory_ui_journey.sql"));

        assertTrue(sql.contains("agent_exploratory_plans"));
        assertTrue(sql.contains("agent_exploratory_runs"));
        assertTrue(sql.contains("agent_exploratory_findings"));
        assertTrue(sql.contains("agent_exploratory_human_reviews"));
        assertTrue(sql.contains("append_agent_exploratory_plan"));
        assertTrue(sql.contains("append_agent_exploratory_run"));
        assertTrue(sql.contains("append_agent_exploratory_findings"));
        assertTrue(sql.contains("append_agent_exploratory_human_review"));
        assertTrue(sql.contains("reject_agent_exploratory_mutation"));
        assertTrue(sql.contains("POLICY_STOPPED"));
        assertTrue(sql.contains("PRIVACY_STOPPED"));
        assertTrue(sql.contains("SCREENSHOT"));
        assertTrue(sql.contains("HAR"));
        assertTrue(sql.contains("CONSOLE"));
        assertTrue(sql.contains("PERSONAL"));
        assertTrue(sql.contains("SECRET"));
        assertTrue(sql.contains("DELETE_RESOURCE"));
        assertTrue(sql.contains("SUBSTRING(p_plan_hash, 1, 16)"));
        assertFalse(sql.toLowerCase().contains("synthetic success"));
    }
}
