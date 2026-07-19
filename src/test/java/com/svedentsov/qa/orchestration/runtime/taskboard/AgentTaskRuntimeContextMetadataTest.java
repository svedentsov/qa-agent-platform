package com.svedentsov.qa.orchestration.runtime.taskboard;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentTaskRuntimeContextMetadataTest {

    @Test
    void rendersTaskBoardRuntimeContextMetadata() {
        AgentTask task = new AgentTask();
        task.setId(UUID.randomUUID());
        task.setBoardId(UUID.randomUUID());
        task.setTraceId("trace-42");
        task.setAssignedAgent("root-cause-analyzer");
        task.setCapabilityProfile("AGENT");

        Map<String, Object> metadata = AgentTaskRuntimeContextMetadata.from(task, "worker-1").toMap();

        assertThat(metadata)
                .containsEntry("requestSource", "agent_task_board")
                .containsEntry("agentTaskId", task.getId().toString())
                .containsEntry("agentTaskBoardId", task.getBoardId().toString())
                .containsEntry("agentTaskWorkerId", "worker-1")
                .containsEntry("agentTaskTraceId", "trace-42")
                .containsEntry("agentTaskAssignedAgent", "root-cause-analyzer")
                .containsEntry("agentTaskCapabilityProfile", "AGENT")
                .containsEntry(AgentTurnContextBuilder.CAPABILITY_PROFILE_KEY, "TASK_WORKER")
                .containsEntry("workerOnlyTaskToolsVisible", true)
                .containsEntry("agentTaskResultImmutable", true);
        assertThatThrownBy(() -> metadata.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void redactsTaskBoardRuntimeContextMetadataBeforeExportingMap() {
        AgentTask task = new AgentTask();
        task.setId(UUID.randomUUID());
        task.setBoardId(UUID.randomUUID());
        task.setTraceId("trace token=TOKEN_TASK_METADATA_TRACE");
        task.setAssignedAgent("root-cause-analyzer token=TOKEN_TASK_METADATA_AGENT");
        task.setCapabilityProfile("AGENT token=TOKEN_TASK_METADATA_PROFILE");

        Map<String, Object> metadata = AgentTaskRuntimeContextMetadata
                .from(task, "worker token=TOKEN_TASK_METADATA_WORKER")
                .toMap();

        assertThat(metadata.toString())
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain(
                        "TOKEN_TASK_METADATA_TRACE",
                        "TOKEN_TASK_METADATA_AGENT",
                        "TOKEN_TASK_METADATA_PROFILE",
                        "TOKEN_TASK_METADATA_WORKER"
                );
    }

    @Test
    void contextPayloadPreservesBaseContextAndAddsRedactedTaskMetadata() {
        AgentTask task = new AgentTask();
        task.setId(UUID.randomUUID());
        task.setBoardId(UUID.randomUUID());
        task.setTraceId("trace token=TOKEN_TASK_CONTEXT_TRACE");
        task.setAssignedAgent("root-cause-analyzer token=TOKEN_TASK_CONTEXT_AGENT");
        task.setCapabilityProfile("AGENT");
        AgentContext base = new AgentContext(
                UUID.randomUUID(),
                "base-trace",
                Map.of("query", "Проверь flaky тесты", "requestSource", "chat")
        );

        AgentContext context = AgentTaskRuntimeContextPayload
                .from(base, task, "worker token=TOKEN_TASK_CONTEXT_WORKER")
                .toAgentContext();

        assertThat(context.sessionId()).isEqualTo(base.sessionId());
        assertThat(context.traceId()).isEqualTo("base-trace");
        assertThat(context.payload())
                .containsEntry("query", "Проверь flaky тесты")
                .containsEntry("requestSource", "agent_task_board")
                .containsEntry("agentTaskId", task.getId().toString())
                .containsEntry(AgentTurnContextBuilder.CAPABILITY_PROFILE_KEY, "TASK_WORKER");
        assertThat(context.payload().toString())
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain(
                        "TOKEN_TASK_CONTEXT_TRACE",
                        "TOKEN_TASK_CONTEXT_AGENT",
                        "TOKEN_TASK_CONTEXT_WORKER"
                );
    }

    @Test
    void addsTaskWorkspaceMetadataWhenPayloadContainsIsolatedWorkspace() {
        AgentTask task = new AgentTask();
        task.setId(UUID.randomUUID());
        task.setBoardId(UUID.randomUUID());
        task.setCapabilityProfile("AGENT");
        AgentTaskInputPayload input = AgentTaskInputPayload.fromApi(Map.of(
                "taskWorkspaceId", "workspace-1",
                "taskWorkspacePath", "C:/repo/.agent-worktrees/workspace-1",
                "taskWorkspaceRuntimeModeId", "ARCHITECT_PLAN",
                "taskWorkspaceRuntimeModeFingerprint", "mode_123",
                "workspaceCapabilityId", "qa.requirements.analyze",
                "workspaceCapabilityVersion", "1",
                "workspaceCapabilityType", "SYSTEM_AGENT"
        ));

        Map<String, Object> metadata = AgentTaskRuntimeContextMetadata.from(task, "worker-1", input).toMap();

        assertThat(metadata)
                .containsEntry("taskWorkspaceId", "workspace-1")
                .containsEntry("taskWorkspacePath", "C:/repo/.agent-worktrees/workspace-1")
                .containsEntry("taskWorkspaceWorkingDirectory", "C:/repo/.agent-worktrees/workspace-1")
                .containsEntry("taskWorkspaceRuntimeModeId", "ARCHITECT_PLAN")
                .containsEntry("taskWorkspaceRuntimeModeFingerprint", "mode_123")
                .containsEntry("workspaceCapabilityId", "qa.requirements.analyze")
                .containsEntry("workspaceCapabilityVersion", "1")
                .containsEntry("workspaceCapabilityType", "SYSTEM_AGENT")
                .containsEntry(AgentTurnContextBuilder.CAPABILITY_PROFILE_KEY, "TASK_WORKER");
    }
    @Test
    void missingTaskInputAndIdentifiersProduceNullableSafeMetadata() {
        AgentTaskRuntimeContextMetadata absent = AgentTaskRuntimeContextMetadata.from(null, null, null);
        AgentTask withoutIds = new AgentTask();
        AgentTaskRuntimeContextMetadata partial = AgentTaskRuntimeContextMetadata.from(
                withoutIds, "worker", AgentTaskInputPayload.fromApi(Map.of()));

        assertThat(absent.toMap())
                .containsEntry("agentTaskId", null)
                .containsEntry("agentTaskBoardId", null)
                .containsEntry("agentTaskWorkerId", null);
        assertThat(partial.toMap())
                .containsEntry("agentTaskId", null)
                .containsEntry("agentTaskBoardId", null)
                .containsEntry("agentTaskWorkerId", "worker");
    }
}
