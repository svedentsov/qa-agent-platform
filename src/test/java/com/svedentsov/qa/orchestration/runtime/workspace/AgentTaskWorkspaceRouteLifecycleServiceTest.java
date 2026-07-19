package com.svedentsov.qa.orchestration.runtime.workspace;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AgentTaskWorkspaceRouteLifecycleServiceTest {

    private final AgentTaskWorkspaceRouteFactory routeFactory = new AgentTaskWorkspaceRouteFactory();
    private final AgentTaskWorkspaceRouteLifecycleService lifecycleService =
            new AgentTaskWorkspaceRouteLifecycleService();

    @Test
    void plannedRouteCannotBeReportedAsCompletedWithoutDurableStepReceipts() {
        AgentTaskWorkspace workspace = new AgentTaskWorkspace();
        workspace.setId(UUID.randomUUID());
        workspace.setTaskTitle("Investigate an HTTP 500 defect and prepare a reproduction");
        workspace.setRepoRoot("C:/repo");
        workspace.setWorktreePath("C:/repo/.agent-worktrees/bug-triage");
        workspace.setBaseRef("HEAD");
        workspace.setBranchName("agent/wt-bug-triage");

        AgentTaskWorkspaceRoute recommended = routeFactory.recommend(
                workspace,
                null,
                Map.of(),
                Instant.parse("2026-07-05T13:00:00Z")
        );

        assertThat(recommended.runId()).isNull();
        assertThat(recommended.startedAt()).isNull();
        assertThat(recommended.finishedAt()).isNull();
        assertThat(lifecycleService.completed(recommended)).isFalse();
        AgentTaskWorkspaceRouteStep firstStep = recommended.steps().get(0);
        assertThat(lifecycleService.findStep(recommended, firstStep.stepId()))
                .get()
                .extracting(AgentTaskWorkspaceRouteStep::agentId)
                .isEqualTo(firstStep.agentId());
        assertThat(lifecycleService.findStep(recommended, " ")).isEmpty();
        assertThat(recommended.steps())
                .allSatisfy(step -> assertThat(step.evidence()).isEmpty());
    }
}
