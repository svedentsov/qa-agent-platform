package com.svedentsov.qa.orchestration.runtime.branch;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class AgentChatBranchMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/V331__Persist_agent_chat_branch_turn_lineage.sql"
    );
    private static final Path EDIT_FORK_MIGRATION = Path.of(
            "src/main/resources/db/migration/V431__Support_exclusive_chat_prompt_edit_forks.sql"
    );

    @Test
    void migrationPersistsImmutableMessageCoordinatesAndExactlyOneActiveBranch() throws IOException {
        String sql = Files.readString(MIGRATION);

        assertThat(sql).contains(
                "ADD COLUMN IF NOT EXISTS branch_id UUID",
                "ADD COLUMN IF NOT EXISTS turn_id UUID",
                "fk_chat_messages_registered_branch",
                "fk_chat_messages_accepted_turn",
                "chk_chat_messages_branch_turn_pair",
                "reject_chat_message_coordinate_mutation",
                "uq_agent_chat_branches_one_active_session",
                "CREATE CONSTRAINT TRIGGER trg_agent_chat_branch_exactly_one_active",
                "CREATE TRIGGER trg_chat_session_default_agent_branch",
                "create_default_agent_chat_branch_for_session",
                "DEFERRABLE INITIALLY DEFERRED"
        );
    }

    @Test
    void activeTranscriptCutsAncestorsAtForkAndAssistantMayFinishOnRegisteredInactiveBranch() throws IOException {
        String sql = Files.readString(MIGRATION);

        assertThat(sql).contains(
                "CREATE OR REPLACE VIEW agent_active_chat_messages",
                "child.fork_point_turn_id AS cutoff_turn_id",
                "(message.created_at, message.id) < (cutoff.created_at, cutoff.id)",
                "NEW.role = 'USER' AND NOT selected_branch_active",
                "evidence_branch_id IS DISTINCT FROM message_branch_id"
        );
        assertThat(sql).doesNotContain("NEW.role = 'ASSISTANT' AND NOT selected_branch_active");
    }

    @Test
    void laterForkStateUpdatesNoLongerRequireParentToRemainActive() throws IOException {
        String sql = Files.readString(MIGRATION);

        assertThat(sql).contains("TG_OP = 'INSERT' AND NOT parent_active");
    }

    @Test
    void editedPromptForkExcludesOriginalUserWhileRegenerationRemainsInclusive() throws IOException {
        String sql = Files.readString(EDIT_FORK_MIGRATION);

        assertThat(sql).contains(
                "fork_point_inclusive BOOLEAN NOT NULL DEFAULT TRUE",
                "child.fork_point_inclusive AS cutoff_inclusive",
                "lineage.cutoff_inclusive = TRUE AND message.id = lineage.cutoff_turn_id",
                "(message.created_at, message.id) < (cutoff.created_at, cutoff.id)"
        );
    }
}
