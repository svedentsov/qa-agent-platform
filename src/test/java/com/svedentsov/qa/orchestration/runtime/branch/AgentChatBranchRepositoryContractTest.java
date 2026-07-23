package com.svedentsov.qa.orchestration.runtime.branch;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AgentChatBranchRepositoryContractTest {

    @Test
    void forkCopyPinsExactSourceVersionAclAndOriginAsInherited() {
        assertThat(AgentChatBranchRepository.COPY_ACTIVE_BINDINGS_SQL)
                .contains(
                        "binding.source_id",
                        "binding.version_id",
                        "binding.owner_id",
                        "binding.tenant_id",
                        "binding.project_id",
                        "binding.space_id",
                        "binding.access_scope",
                        "binding.alias_at_bind_time",
                        "'INHERITED'",
                        ":forkBranchId",
                        ":forkPointTurnId",
                        "agent_session_artifact_binding_origins"
                )
                .doesNotContain("current_version_id");
    }

    @Test
    void regenerateValidatesForkPointAgainstActiveTranscriptAndSwitchUsesAssistantPersistedBranch() {
        assertThat(AgentChatBranchRepository.LOCK_USER_TURN_SQL)
                .contains("agent_active_chat_messages", "message.role = 'USER'")
                .contains("message.session_id = :sessionId", "message.id = :turnId");
        assertThat(AgentChatBranchRepository.LOCK_ASSISTANT_BRANCH_SQL)
                .contains("message.role = 'ASSISTANT'", "message.branch_id")
                .contains("message.session_id = :sessionId", "message.id = :assistantMessageId")
                .doesNotContain("parentMessageId");
    }

    @Test
    void branchStateChangesAreSessionSerializedAndOptimisticCasGuarded() {
        assertThat(AgentChatBranchRepository.LOCK_SESSION_SQL)
                .contains("pg_advisory_xact_lock", ":sessionId");
        assertThat(AgentChatBranchRepository.DEACTIVATE_BRANCH_SQL)
                .contains("optimistic_version = :optimisticVersion", "active = TRUE")
                .contains("optimistic_version = optimistic_version + 1");
        assertThat(AgentChatBranchRepository.ACTIVATE_BRANCH_SQL)
                .contains("optimistic_version = :optimisticVersion", "active = FALSE")
                .contains("optimistic_version = optimistic_version + 1");
    }

    @Test
    void forkInsertCarriesExplicitInclusiveModeAndOptionsUsePersistedAssistantCoordinates() {
        assertThat(AgentChatBranchRepository.INSERT_FORK_SQL)
                .contains("fork_point_inclusive", ":forkPointInclusive");
        assertThat(AgentChatBranchRepository.LIST_BRANCH_OPTIONS_SQL)
                .contains("representative.id AS assistant_message_id", "message.branch_id = branch.branch_id")
                .contains("message.role = 'ASSISTANT'");
    }
}
