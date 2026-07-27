package com.svedentsov.qa.issues.application.service;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class IssueChatDefectJourneyMigrationContractTest {

    @Test
    void migrationBindsPreviewApprovalIssueAndReceiptAtomically() throws Exception {
        String sql = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V463__Create_chat_confirmed_issue_defect_journey.sql"
        ));

        assertThat(sql)
                .contains("CREATE TABLE IF NOT EXISTS agent_chat_issue_defect_journeys")
                .contains("session_id")
                .contains("branch_id")
                .contains("preview_turn_id")
                .contains("approval_turn_id")
                .contains("actor_id")
                .contains("project_id")
                .contains("preview_hash")
                .contains("receipt_digest")
                .contains("prepare_agent_chat_issue_defect_preview")
                .contains("confirm_agent_chat_issue_defect_preview")
                .contains("item.approval_turn_id = p_approval_turn_id")
                .contains("project.created_by = p_actor_id::TEXT")
                .contains("INSERT INTO issues")
                .contains("UPDATE agent_chat_issue_defect_journeys")
                .contains("status = 'CONSUMED'")
                .contains("REVOKE INSERT, UPDATE, DELETE, TRUNCATE")
                .contains("GRANT EXECUTE ON FUNCTION")
                .doesNotContain("GRANT INSERT")
                .doesNotContain("GRANT UPDATE")
                .doesNotContain("GRANT DELETE");
    }
}
