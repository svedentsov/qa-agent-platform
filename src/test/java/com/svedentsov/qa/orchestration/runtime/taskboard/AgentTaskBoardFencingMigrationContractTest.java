package com.svedentsov.qa.orchestration.runtime.taskboard;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class AgentTaskBoardFencingMigrationContractTest {

    @Test
    void migrationAddsMonotonicClaimVersionAndLeaseToken() throws Exception {
        String sql = Files.readString(Path.of(
                "src/main/resources/db/migration/V341__Fence_agent_runtime_task_leases.sql"
        ));

        assertThat(sql)
                .contains("claim_version BIGINT NOT NULL DEFAULT 0")
                .contains("fencing_token BIGINT NOT NULL DEFAULT 0")
                .contains("idx_agent_runtime_tasks_claim_version");
    }
}
