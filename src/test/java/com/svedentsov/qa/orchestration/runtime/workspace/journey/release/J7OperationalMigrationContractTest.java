package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class J7OperationalMigrationContractTest {

    @Test
    void v396BindsSixSuccessfulRunsAndResumesOnlyTheExactPublicationTask() throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/V396__Operationalize_release_gate_journey.sql"));

        assertTrue(sql.contains("agent_release_evidence_selections"));
        assertTrue(sql.contains("agent_release_evidence_selection_runs"));
        assertTrue(sql.contains("J1_REQUIREMENTS_TO_TESTS"));
        assertTrue(sql.contains("J2_IMPACT_REGRESSION"));
        assertTrue(sql.contains("J3_FAILURE_TRIAGE"));
        assertTrue(sql.contains("J4_EXPLORATORY_UI"));
        assertTrue(sql.contains("J5_SECURITY_REVIEW"));
        assertTrue(sql.contains("J6_TEST_DATA"));
        assertTrue(sql.contains("terminal.run_status = 'SUCCEEDED'"));
        assertTrue(sql.contains("receipt.outcome <> 'SUCCEEDED'"));
        assertTrue(sql.contains("receipt.receipt_digest <> encode"));

        assertTrue(sql.contains("publication_step_id"));
        assertTrue(sql.contains("publication_task_id"));
        assertTrue(sql.contains("wait_agent_release_gate_review"));
        assertTrue(sql.contains("agent_release_gate_review_resume_events"));
        assertTrue(sql.contains("lease.task_id = p_publication_task_id"));
        assertTrue(sql.contains("lease.worker_id = BTRIM(p_worker_id)"));
        assertTrue(sql.contains("lease.fencing_token = p_fencing_token"));
        assertTrue(sql.contains("app.j7_approval_transition_task"));
        assertTrue(sql.contains("status = 'WAITING_APPROVAL'"));
        assertTrue(sql.contains("status = 'QUEUED'"));
        assertTrue(sql.contains("request_record.publication_task_id"));
        assertFalse(sql.contains("UPDATE agent_runtime_tasks\n        SET status = 'QUEUED'\n        WHERE id <>"));
    }

    @Test
    void statusPublicationPreservesOutcomeAndAuthorizesReleaseOnlyForGo() throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/V396__Operationalize_release_gate_journey.sql"));

        assertTrue(sql.contains("outcome IN ('GO', 'NO_GO', 'CONDITIONAL', 'NOT_EVALUATED')"));
        assertTrue(sql.contains("release_authorized = (outcome = 'GO')"));
        assertTrue(sql.contains("review_record.reviewed_outcome <> decision_record.outcome"));
        assertTrue(sql.contains("'releaseAuthorized', decision_record.outcome = 'GO'"));
        assertTrue(sql.contains("review_record.disposition <> 'ACKNOWLEDGED'"));
        assertFalse(sql.contains("decision_record.outcome <> 'GO'"));
        assertFalse(sql.toLowerCase().contains("synthetic success"));
    }
}
