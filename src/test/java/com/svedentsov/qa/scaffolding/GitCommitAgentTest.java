package com.svedentsov.qa.scaffolding;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.web.infrastructure.config.FileManagerProperties;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class GitCommitAgentTest {

    @Test
    void localOutboxRecordsCommitWithoutTouchingRepositoryBranches() {
        FileManagerProperties properties = new FileManagerProperties();
        properties.setProjectRootDir(".");
        properties.setUploadDir("uploads");
        properties.setAllowedMimeTypes(List.of("text/plain"));
        GitCommitAgent agent = new GitCommitAgent(properties);

        AgentResult result = agent.execute(new AgentContext(Map.of(
                "branch_name", "feature/autogen-smoke",
                "commit_message", "feat: local outbox smoke",
                "file_paths", List.of("build/autonomous-developer-workspaces/smoke/file.txt"),
                "localOutbox", true
        ))).block();

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
        assertThat(result.summary())
                .contains("source=local-outbox")
                .contains("feature/autogen-smoke")
                .contains("local-git-");
        assertThat(result.details())
                .containsEntry("source", "local-outbox")
                .containsEntry("localOutbox", true);
    }
}
