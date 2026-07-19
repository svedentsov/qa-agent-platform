package com.svedentsov.qa.orchestration.runtime.workspace.execution;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class WorkspaceExecutionBoundaryTest {

    private static final Path ROOT = Path.of(
            "src/main/java/com/svedentsov/qa/orchestration/runtime/workspace/execution");

    @Test
    void durableCompletionHasNoTextualAgentResultShortcut() throws IOException {
        String completion = Files.readString(ROOT.resolve("CompleteWorkspaceStepUseCase.java"));
        String contracts = Files.readString(ROOT.resolve("WorkspaceExecutionContracts.java"));
        assertThat(completion)
                .contains("WorkspaceExecutionReceiptVerifier")
                .contains("codec.encodeReceipt")
                .doesNotContain("import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult")
                .doesNotContain("completed()");
        assertThat(contracts)
                .contains("RouteBinding")
                .contains("FrozenProfileBinding")
                .contains("capabilityVersion")
                .contains("capabilityType")
                .contains("inputHash")
                .contains("outputHash")
                .contains("VerifiedArtifactReference")
                .doesNotContain("finalAnswer");
    }

    @Test
    void orch402DoesNotModifyOrDependOnLegacyWorkspaceServiceOrRouteFactory() throws IOException {
        String all = Files.walk(ROOT)
                .filter(path -> path.toString().endsWith(".java"))
                .map(path -> {
                    try {
                        return Files.readString(path);
                    } catch (IOException error) {
                        throw new IllegalStateException(error);
                    }
                })
                .reduce("", (left, right) -> left + right);
        assertThat(all)
                .doesNotContain("AgentTaskWorkspaceService")
                .doesNotContain("AgentTaskWorkspaceRouteFactory")
                .doesNotContain("AgentTaskWorkspaceRouteStep");
    }
}
