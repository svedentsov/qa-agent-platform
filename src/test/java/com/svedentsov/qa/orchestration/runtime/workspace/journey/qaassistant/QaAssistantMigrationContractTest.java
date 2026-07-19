package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QaAssistantMigrationContractTest {

    @Test
    void migrationMakesScopePlanAndOfficialProgressAnImmutableJournal() throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/V371__Create_qa_assistant_journal.sql"
        ));

        assertTrue(sql.contains("agent_qa_assistant_journal"));
        assertTrue(sql.contains("tenant_id"));
        assertTrue(sql.contains("project_id"));
        assertTrue(sql.contains("session_id"));
        assertTrue(sql.contains("workspace_id"));
        assertTrue(sql.contains("PLAN_SHOWN"));
        assertTrue(sql.contains("RUN_STARTED"));
        assertTrue(sql.contains("RUN_SYNCHRONIZED"));
        assertTrue(sql.contains("append_agent_qa_assistant_journal"));
        assertTrue(sql.contains("reject_agent_qa_assistant_journal_mutation"));
        assertTrue(sql.contains("QA assistant cannot run a different plan"));
        assertFalse(sql.toLowerCase().contains("synthetic success"));
    }

    @Test
    void workspaceBindingAndIndependentApprovalAreImmutableAndExact() throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/V375__Bind_qa_assistant_to_workspace_execution.sql"
        ));

        assertTrue(sql.contains("agent_qa_assistant_run_bindings"));
        assertTrue(sql.contains("workspace_run_id"));
        assertTrue(sql.contains("requested_at"));
        assertTrue(sql.contains("acceptance_hash"));
        assertTrue(sql.contains("agent_qa_assistant_approval_requests"));
        assertTrue(sql.contains("agent_qa_assistant_approval_decisions"));
        assertTrue(sql.contains("append_qa_assistant_approval_request"));
        assertTrue(sql.contains("decide_qa_assistant_approval"));
        assertTrue(sql.contains("requires an independent reviewer"));
        assertTrue(sql.contains("approval request expired"));
        assertTrue(sql.contains("approval decision replay mismatch"));
        assertTrue(sql.contains("append-only"));
        assertTrue(sql.indexOf("IF FOUND THEN", sql.indexOf("decide_qa_assistant_approval"))
            < sql.indexOf("approval request expired", sql.indexOf("decide_qa_assistant_approval")));
    }
}
