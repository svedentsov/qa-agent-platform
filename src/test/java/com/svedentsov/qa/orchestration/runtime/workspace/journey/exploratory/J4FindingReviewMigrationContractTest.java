package com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class J4FindingReviewMigrationContractTest {

    @Test
    void v398AddsImmutablePerFindingReviewAndPreservesEveryExactApprovalBranch() throws Exception {
        String sql = Files.readString(Path.of(
                "src/main/resources/db/migration/V398__Create_j4_durable_finding_review.sql"));

        assertTrue(sql.contains("agent_exploratory_review_pauses"));
        assertTrue(sql.contains("agent_exploratory_finding_review_decisions"));
        assertTrue(sql.contains("uq_agent_exploratory_finding_review_once"));
        assertTrue(sql.contains("reject_agent_exploratory_review_mutation"));
        assertTrue(sql.contains("register_agent_exploratory_review_pause"));
        assertTrue(sql.contains("wait_agent_exploratory_finding_review"));
        assertTrue(sql.contains("decide_agent_exploratory_finding_review"));
        assertTrue(sql.contains("BTRIM(p_reviewer_subject) = pause_record.requested_by"));
        assertTrue(sql.contains("decision_count = expected_count"));

        assertTrue(sql.contains("app.j1_approval_transition_task"));
        assertTrue(sql.contains("app.j2_approval_transition_task"));
        assertTrue(sql.contains("app.j3_approval_transition_task"));
        assertTrue(sql.contains("app.j4_approval_transition_task"));
        assertTrue(sql.contains("WAITING_APPROVAL can only be entered by an exact approval pause transition"));
        assertTrue(sql.contains("WAITING_APPROVAL can only resume through an exact approval"));
        assertFalse(sql.contains("trusted := TRUE"));
        assertFalse(sql.toLowerCase().contains("synthetic success"));
    }
}
