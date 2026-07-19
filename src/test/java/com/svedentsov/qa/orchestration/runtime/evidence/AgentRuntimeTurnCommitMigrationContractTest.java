package com.svedentsov.qa.orchestration.runtime.evidence;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeTurnCommitMigrationContractTest {

    @Test
    void migrationMakesOutcomeAndOutboxUniquePerAcceptedTurnBranch() throws Exception {
        String sql = Files.readString(Path.of(
                "src/main/resources/db/migration/V344__Create_atomic_agent_turn_commit_outbox.sql"));
        String repository = Files.readString(Path.of(
                "src/main/java/com/svedentsov/qa/orchestration/runtime/evidence/AgentRuntimeTurnCommitRepository.java"));
        assertThat(sql)
                .contains("PRIMARY KEY (branch_id, turn_id)")
                .contains("assistant_message_id UUID NOT NULL UNIQUE")
                .contains("UNIQUE (branch_id, turn_id)")
                .contains("REFERENCES agent_turn_commits(branch_id, turn_id)")
                .contains("validate_agent_turn_commit_coordinates");
        assertThat(repository)
                .contains("WITH prior_commit AS MATERIALIZED")
                .contains("FOR UPDATE")
                .contains("INSERT INTO agent_turn_commit_outbox")
                .contains("jsonb_build_object")
                .contains("ON CONFLICT (branch_id, turn_id) DO UPDATE SET")
                .contains("agent_turn_commits.outcome = 'PENDING_APPROVAL'")
                .contains("WHERE (SELECT mode FROM eligible) = 'TRANSITION'")
                .contains("JOIN eligible ON eligible.mode <> 'EXACT'");
    }
}
