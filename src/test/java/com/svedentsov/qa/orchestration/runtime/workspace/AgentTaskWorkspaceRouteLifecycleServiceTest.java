package com.svedentsov.qa.orchestration.runtime.workspace;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AgentTaskWorkspaceRouteLifecycleServiceTest {

    private final AgentTaskWorkspaceRouteFactory routeFactory = new AgentTaskWorkspaceRouteFactory();
    private final AgentTaskWorkspaceRouteLifecycleService lifecycleService =
            new AgentTaskWorkspaceRouteLifecycleService(new AgentTaskWorkspaceRouteStepEvidenceFactory());

    @Test
    void movesRouteThroughRunStatesAndKeepsStepEvidenceInOnePlace() {
        AgentTaskWorkspace workspace = new AgentTaskWorkspace();
        workspace.setId(UUID.randomUUID());
        workspace.setTaskTitle("Разбери баг-репорт: HTTP 500, найди дубликаты и подготовь repro");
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
        UUID runId = UUID.randomUUID();

        AgentTaskWorkspaceRoute running = lifecycleService.start(
                recommended,
                workspace,
                runId,
                Instant.parse("2026-07-05T13:01:00Z")
        );
        AgentTaskWorkspaceRoute completed = lifecycleService.complete(
                running,
                workspace,
                runId,
                Instant.parse("2026-07-05T13:05:00Z")
        );

        assertThat(running.status()).isEqualTo(AgentTaskWorkspaceRouteStatus.RUNNING);
        assertThat(running.startedAt()).isEqualTo(Instant.parse("2026-07-05T13:01:00Z"));
        assertThat(running.steps())
                .allSatisfy(step -> assertThat(step.evidence())
                        .containsEntry("summary", "Шаг запущен")
                        .containsEntry("runId", runId.toString()));

        assertThat(completed.status()).isEqualTo(AgentTaskWorkspaceRouteStatus.COMPLETED);
        assertThat(completed.finishedAt()).isEqualTo(Instant.parse("2026-07-05T13:05:00Z"));
        assertThat(lifecycleService.completed(completed)).isTrue();
        assertThat(lifecycleService.findStep(completed, "bug-duplicate-scan"))
                .get()
                .extracting(AgentTaskWorkspaceRouteStep::agentId)
                .isEqualTo("bug-duplicate-detector");
        assertThat(lifecycleService.findStep(completed, " ")).isEmpty();
        assertThat(completed.steps())
                .allSatisfy(step -> assertThat(step.evidence())
                        .containsEntry("summary", "Шаг завершен и записал ожидаемые артефакты")
                        .containsEntry("recordedAt", "2026-07-05T13:05:00Z"));
    }
}
