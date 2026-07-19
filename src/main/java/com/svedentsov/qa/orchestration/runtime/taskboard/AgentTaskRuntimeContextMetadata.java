package com.svedentsov.qa.orchestration.runtime.taskboard;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Типизированные метаданные, которые связывают контекст агентской среды с устойчивой задачей доски.
 */
final record AgentTaskRuntimeContextMetadata(
        String taskId,
        String boardId,
        String workerId,
        String traceId,
        String assignedAgent,
        String capabilityProfile,
        String taskWorkspaceId,
        String taskWorkspacePath,
        String taskWorkspaceRuntimeModeId,
        String taskWorkspaceRuntimeModeFingerprint,
        String workspaceCapabilityId,
        String workspaceCapabilityVersion,
        String workspaceCapabilityType
) {

    private static final String REQUEST_SOURCE = "agent_task_board";

    AgentTaskRuntimeContextMetadata {
        taskId = safe(taskId);
        boardId = safe(boardId);
        workerId = safe(workerId);
        traceId = safe(traceId);
        assignedAgent = safe(assignedAgent);
        capabilityProfile = safe(capabilityProfile);
        taskWorkspaceId = safe(taskWorkspaceId);
        taskWorkspacePath = safe(taskWorkspacePath);
        taskWorkspaceRuntimeModeId = safe(taskWorkspaceRuntimeModeId);
        taskWorkspaceRuntimeModeFingerprint = safe(taskWorkspaceRuntimeModeFingerprint);
        workspaceCapabilityId = safe(workspaceCapabilityId);
        workspaceCapabilityVersion = safe(workspaceCapabilityVersion);
        workspaceCapabilityType = safe(workspaceCapabilityType);
    }

    static AgentTaskRuntimeContextMetadata from(AgentTask task, String workerId, AgentTaskInputPayload inputPayload) {
        AgentTaskInputPayload input = inputPayload == null ? AgentTaskInputPayload.fromApi(Map.of()) : inputPayload;
        return new AgentTaskRuntimeContextMetadata(
                task == null || task.getId() == null ? null : task.getId().toString(),
                task == null || task.getBoardId() == null ? null : task.getBoardId().toString(),
                workerId,
                task == null ? null : task.getTraceId(),
                task == null ? null : task.getAssignedAgent(),
                task == null ? null : task.getCapabilityProfile(),
                input.taskWorkspaceId(),
                input.taskWorkspacePath(),
                input.taskWorkspaceRuntimeModeId(),
                input.taskWorkspaceRuntimeModeFingerprint(),
                input.workspaceCapabilityId(),
                input.workspaceCapabilityVersion(),
                input.workspaceCapabilityType()
        );
    }

    static AgentTaskRuntimeContextMetadata from(AgentTask task, String workerId) {
        return from(task, workerId, AgentTaskInputPayload.fromApi(Map.of()));
    }

    Map<String, Object> toMap() {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("requestSource", REQUEST_SOURCE);
        metadata.put("agentTaskId", taskId);
        metadata.put("agentTaskBoardId", boardId);
        metadata.put("agentTaskWorkerId", workerId);
        metadata.put("agentTaskTraceId", traceId);
        metadata.put("agentTaskAssignedAgent", assignedAgent);
        metadata.put("agentTaskCapabilityProfile", capabilityProfile);
        metadata.put("taskWorkspaceId", taskWorkspaceId);
        metadata.put("taskWorkspacePath", taskWorkspacePath);
        metadata.put("taskWorkspaceWorkingDirectory", taskWorkspacePath);
        metadata.put("taskWorkspaceRuntimeModeId", taskWorkspaceRuntimeModeId);
        metadata.put("taskWorkspaceRuntimeModeFingerprint", taskWorkspaceRuntimeModeFingerprint);
        metadata.put("workspaceCapabilityId", workspaceCapabilityId);
        metadata.put("workspaceCapabilityVersion", workspaceCapabilityVersion);
        metadata.put("workspaceCapabilityType", workspaceCapabilityType);
        metadata.put(AgentTurnContextBuilder.CAPABILITY_PROFILE_KEY, CapabilityProfile.TASK_WORKER.name());
        metadata.put("workerOnlyTaskToolsVisible", true);
        metadata.put("agentTaskResultImmutable", true);
        return AgentRuntimeImmutableMaps.copyNullableValues(metadata);
    }

    private static String safe(String value) {
        return value == null ? null : AgentRuntimeRedactor.redactText(value);
    }
}
