package com.svedentsov.qa.orchestration.runtime.workspace;

import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskBoard;
import com.svedentsov.qa.orchestration.runtime.workspace.route.RouteDefinitionIntegrity;
import com.svedentsov.qa.orchestration.runtime.workspace.route.RouteDefinitionSnapshot;
import com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceJourney;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.*;

class WorkspaceExecutionPlanAdapterTest {

    private final WorkspaceExecutionPlanAdapter adapter = new WorkspaceExecutionPlanAdapter();

    @Test
    void createsDeterministicTypedPlanBoundToFrozenRouteProfileAndBoardScope() {
        UUID workspaceId = UUID.randomUUID();
        UUID routeId = UUID.randomUUID();
        AgentTaskWorkspace workspace = workspace(workspaceId, routeId);
        AgentTaskBoard board = board(workspace.getTaskBoardId());
        AgentTaskWorkspaceRoute route = route(workspaceId, routeId, RouteDefinitionIntegrity.VERIFIED);

        var first = adapter.command(workspace, board, route, "tester");
        var retry = adapter.command(workspace, board, route, "tester");

        assertThat(first.runId()).isEqualTo(retry.runId());
        assertThat(first.idempotencyKey()).isEqualTo(retry.idempotencyKey());
        assertThat(first.scope().tenantId()).isEqualTo("tenant-a");
        assertThat(first.scope().projectId()).isEqualTo(board.getProjectId());
        assertThat(first.scope().sessionId()).isEqualTo(board.getSessionId());
        assertThat(first.plan().route().journey()).isEqualTo(WorkspaceJourney.J1_REQUIREMENTS_TO_TESTS);
        assertThat(first.plan().route().snapshotHash()).hasSize(64);
        assertThat(first.plan().profile().profileHash()).hasSize(64);
        assertThat(first.plan().steps()).hasSize(2);
        assertThat(first.plan().steps().get(1).dependsOnStepIds())
                .containsExactly(first.plan().steps().getFirst().stepId());
        assertThat(first.plan().steps().getFirst().capabilityId()).isEqualTo("qa.requirements.analyze");
        assertThat(first.plan().steps().getFirst().capabilityType())
                .isEqualTo(AgentCapabilityType.SYSTEM_AGENT);
        assertThat(first.plan().steps().getFirst().input())
                .containsEntry("workspaceCapabilityId", "qa.requirements.analyze")
                .containsEntry("workspaceCapabilityVersion", "1")
                .containsEntry("workspaceCapabilityType", "SYSTEM_AGENT");
        assertThat(first.plan().steps().getFirst().input().get("agentMentions").toString())
                .contains("tms-chat");
        assertThat(first.plan().steps()).extracting(step -> step.input().get("runId"))
                .containsOnly(first.runId().toString());
        assertThat(first.plan().steps()).extracting(step -> step.input().get("taskWorkspacePath"))
                .containsOnly("C:/trusted-worktree");
        assertThat(first.plan().steps()).extracting(step -> step.input().get("sessionId"))
                .containsOnly(board.getSessionId().toString());
    }

    @Test
    void rejectsLegacyOrUnverifiedRouteInsteadOfCreatingTasks() {
        UUID workspaceId = UUID.randomUUID();
        UUID routeId = UUID.randomUUID();
        AgentTaskWorkspace workspace = workspace(workspaceId, routeId);

        assertThatThrownBy(() -> adapter.command(
                workspace,
                board(workspace.getTaskBoardId()),
                route(workspaceId, routeId, RouteDefinitionIntegrity.LEGACY_UNVERIFIED),
                "tester"
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("verified typed route");
    }

    @Test
    void copiesOnlyTypedVerifiedAuthorityIntoEveryDurableStepInput() {
        UUID workspaceId = UUID.randomUUID();
        UUID routeId = UUID.randomUUID();
        AgentTaskWorkspace workspace = workspace(workspaceId, routeId);
        AgentTaskBoard board = board(workspace.getTaskBoardId());
        UUID artifactId = UUID.randomUUID();
        ContextReference context = new ContextReference(
                "REQUIREMENT_SNAPSHOT", artifactId.toString(), artifactId,
                "qa.context.requirement-snapshot", 1, "a".repeat(64),
                UUID.randomUUID(), "workspace-evidence-receipt",
                Instant.parse("2026-07-12T10:00:00Z"));
        Authority authority = new Authority(
                "b".repeat(64), "c".repeat(64), "d".repeat(64), List.of(context));

        var command = adapter.command(
                workspace, board, route(workspaceId, routeId, RouteDefinitionIntegrity.VERIFIED),
                "tester", authority);

        assertThat(command.plan().steps()).allSatisfy(step -> {
            assertThat(step.input()).containsKeys(
                    "workspaceTenantId", "workspaceProjectId", "workspaceJourneyAuthority");
            @SuppressWarnings("unchecked")
            Map<String, Object> stored = (Map<String, Object>) step.input()
                    .get("workspaceJourneyAuthority");
            assertThat(stored)
                    .containsEntry("schemaVersion", "workspace-journey-authority-v1")
                    .containsEntry("scopeHash", authority.scopeHash())
                    .containsEntry("planHash", authority.planHash())
                    .containsEntry("bindingHash", authority.bindingHash());
            assertThat(stored.get("contextReferences").toString())
                    .contains(artifactId.toString())
                    .contains("qa.context.requirement-snapshot")
                    .contains("workspace-evidence-receipt");
        });
    }

    private AgentTaskWorkspace workspace(UUID workspaceId, UUID routeId) {
        AgentTaskWorkspace workspace = new AgentTaskWorkspace();
        workspace.setId(workspaceId);
        workspace.setTaskBoardId(UUID.randomUUID());
        workspace.setAgentRouteId(routeId);
        workspace.setRouteStatus("RECOMMENDED");
        workspace.setAgentRouteJson("{\"routeId\":\"" + routeId + "\",\"status\":\"RECOMMENDED\"}");
        workspace.setRuntimeModeId("TMS_WORKER");
        workspace.setRuntimeModeFingerprint("mode_fp");
        workspace.setRuntimeProfileStatus("FROZEN");
        workspace.setRuntimeProfileJson("{\"runtimeModeId\":\"TMS_WORKER\",\"fingerprint\":\"mode_fp\"}");
        workspace.setWorktreePath("C:/trusted-worktree");
        workspace.setTaskTitle("Сформировать тесты по требованиям");
        return workspace;
    }

    private AgentTaskBoard board(UUID boardId) {
        AgentTaskBoard board = new AgentTaskBoard();
        board.setId(boardId);
        board.setTenantId("tenant-a");
        board.setProjectId(UUID.randomUUID());
        board.setSessionId(UUID.randomUUID());
        board.setWorkspaceId(UUID.randomUUID().toString());
        return board;
    }

    private AgentTaskWorkspaceRoute route(
            UUID workspaceId,
            UUID routeId,
            RouteDefinitionIntegrity integrity
    ) {
        AgentTaskWorkspaceRouteStep first = step(
                "requirements", null, "tms-chat", "qa.requirements.analyze");
        AgentTaskWorkspaceRouteStep second = step(
                "draft", "requirements", "test-case-draft-generator", "qa.tests.draft");
        return new AgentTaskWorkspaceRoute(
                routeId,
                workspaceId,
                null,
                AgentTaskWorkspaceRouteStatus.RECOMMENDED,
                "Requirements to tests",
                "Typed route",
                "matched",
                1.0,
                "tms-chat",
                RouteOutcomeDescriptor.empty(),
                List.of(first, second),
                List.of(),
                Map.of("profileCompatible", true),
                Map.of("profileCompatible", true),
                Instant.parse("2026-01-01T00:00:00Z"),
                null,
                null,
                new RouteDefinitionSnapshot(
                        WorkspaceJourney.J1_REQUIREMENTS_TO_TESTS,
                        1,
                        "j1-requirements-to-tests",
                        1,
                        "a".repeat(64),
                        integrity
                )
        );
    }

    private AgentTaskWorkspaceRouteStep step(
            String stepId,
            String parent,
            String agentId,
            String capabilityId
    ) {
        return new AgentTaskWorkspaceRouteStep(
                stepId,
                parent,
                agentId,
                AgentTaskWorkspaceRouteRole.WORKER,
                AgentTaskWorkspaceRouteStepStatus.PENDING,
                "Execute " + stepId,
                "Produce verified " + stepId,
                "C:/trusted-worktree",
                "TMS_WORKER",
                "mode_fp",
                Map.of(
                        "allowedByProfile", true,
                        "requiredCapabilities", List.of(Map.of(
                                "id", capabilityId,
                                "version", 1,
                                "type", AgentCapabilityType.SYSTEM_AGENT.name()
                        ))
                ),
                Map.of(),
                List.of(stepId + ".json"),
                List.of("schema"),
                Map.of()
        );
    }
}
