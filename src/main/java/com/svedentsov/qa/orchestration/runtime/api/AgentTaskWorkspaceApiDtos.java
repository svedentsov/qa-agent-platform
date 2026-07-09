package com.svedentsov.qa.orchestration.runtime.api;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspace;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceCheck;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceDefect;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceDiff;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceEvent;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceMergeGateResult;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceStatus;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Описывает вложенный компонент Agent Task Workspace API Dtos, используемый в контуре HTTP API agent runtime.
 */
public final class AgentTaskWorkspaceApiDtos {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };
    private static final TypeReference<List<Object>> LIST_TYPE = new TypeReference<>() {
    };

    private AgentTaskWorkspaceApiDtos() {
    }

    /**
     * Хранит компактный набор данных Workspace, передаваемый внутри контура HTTP API agent runtime.
     */
    public record Workspace(
            UUID id,
            UUID taskBoardId,
            UUID taskId,
            String taskTitle,
            AgentTaskWorkspaceStatus status,
            String repoRoot,
            String worktreePath,
            String baseRef,
            String branchName,
            String runtimeModeId,
            String runtimeModeFingerprint,
            String runtimeProfileStatus,
            Map<String, Object> runtimeProfile,
            String createdBy,
            UUID lastRunId,
            UUID agentRouteId,
            String routeStatus,
            Map<String, Object> agentRoute,
            Map<String, Object> worktreeLifecycle,
            boolean cleanupRequired,
            String failureType,
            String failureMessage,
            List<Object> warnings,
            Instant createdAt,
            Instant updatedAt
    ) {
        static Workspace from(AgentTaskWorkspace workspace, ObjectMapper objectMapper) {
            return new Workspace(
                    workspace.getId(),
                    workspace.getTaskBoardId(),
                    workspace.getTaskId(),
                    workspace.getTaskTitle(),
                    workspace.getStatus(),
                    workspace.getRepoRoot(),
                    workspace.getWorktreePath(),
                    workspace.getBaseRef(),
                    workspace.getBranchName(),
                    workspace.getRuntimeModeId(),
                    workspace.getRuntimeModeFingerprint(),
                    workspace.getRuntimeProfileStatus(),
                    jsonMap(workspace.getRuntimeProfileJson(), objectMapper),
                    workspace.getCreatedBy(),
                    workspace.getLastRunId(),
                    workspace.getAgentRouteId(),
                    workspace.getRouteStatus(),
                    jsonMap(workspace.getAgentRouteJson(), objectMapper),
                    jsonMap(workspace.getWorktreeLifecycleJson(), objectMapper),
                    Boolean.TRUE.equals(workspace.getCleanupRequired()),
                    workspace.getFailureType(),
                    AgentRuntimeRedactor.redactText(workspace.getFailureMessage()),
                    jsonList(workspace.getWarningsJson(), objectMapper),
                    workspace.getCreatedAt(),
                    workspace.getUpdatedAt()
            );
        }
    }

    /**
     * Хранит компактный набор данных Detail, передаваемый внутри контура HTTP API agent runtime.
     */
    public record Detail(
            Workspace workspace,
            List<Check> checks,
            List<Defect> defects,
            List<Event> events
    ) {
    }

    /**
     * Хранит компактный набор данных Event, передаваемый внутри контура HTTP API agent runtime.
     */
    public record Event(
            UUID id,
            UUID workspaceId,
            String eventType,
            String actor,
            String reason,
            String statusBefore,
            String statusAfter,
            Map<String, Object> details,
            List<Object> evidenceRefs,
            Instant createdAt
    ) {
        static Event from(AgentTaskWorkspaceEvent event, ObjectMapper objectMapper) {
            return new Event(
                    event.getId(),
                    event.getWorkspaceId(),
                    event.getEventType(),
                    event.getActor(),
                    AgentRuntimeRedactor.redactText(event.getReason()),
                    event.getStatusBefore(),
                    event.getStatusAfter(),
                    jsonMap(event.getDetailsJson(), objectMapper),
                    jsonList(event.getEvidenceRefsJson(), objectMapper),
                    event.getCreatedAt()
            );
        }
    }

    /**
     * Хранит компактный набор данных Check, передаваемый внутри контура HTTP API agent runtime.
     */
    public record Check(
            UUID id,
            UUID workspaceId,
            String checkType,
            String command,
            String status,
            Integer exitCode,
            Instant startedAt,
            Instant finishedAt,
            String summary,
            String logRef,
            String routeStepId,
            String assignedAgentId,
            Map<String, Object> evidence,
            Instant createdAt,
            Instant updatedAt
    ) {
        static Check from(AgentTaskWorkspaceCheck check, ObjectMapper objectMapper) {
            return new Check(
                    check.getId(),
                    check.getWorkspaceId(),
                    check.getCheckType(),
                    check.getCommand(),
                    check.getStatus() == null ? "" : check.getStatus().name(),
                    check.getExitCode(),
                    check.getStartedAt(),
                    check.getFinishedAt(),
                    check.getSummary(),
                    check.getLogRef(),
                    check.getRouteStepId(),
                    check.getAssignedAgentId(),
                    jsonMap(check.getEvidenceJson(), objectMapper),
                    check.getCreatedAt(),
                    check.getUpdatedAt()
            );
        }
    }

    /**
     * Хранит компактный набор данных Defect, передаваемый внутри контура HTTP API agent runtime.
     */
    public record Defect(
            UUID id,
            UUID workspaceId,
            String scenarioId,
            String severity,
            String status,
            String observed,
            String expected,
            String fixSummary,
            String retestStatus,
            String routeStepId,
            String assignedAgentId,
            Map<String, Object> evidence,
            Instant createdAt,
            Instant updatedAt,
            Instant closedAt
    ) {
        static Defect from(AgentTaskWorkspaceDefect defect, ObjectMapper objectMapper) {
            return new Defect(
                    defect.getId(),
                    defect.getWorkspaceId(),
                    defect.getScenarioId(),
                    defect.getSeverity(),
                    defect.getStatus() == null ? "" : defect.getStatus().name(),
                    defect.getObserved(),
                    defect.getExpected(),
                    defect.getFixSummary(),
                    defect.getRetestStatus(),
                    defect.getRouteStepId(),
                    defect.getAssignedAgentId(),
                    jsonMap(defect.getEvidenceJson(), objectMapper),
                    defect.getCreatedAt(),
                    defect.getUpdatedAt(),
                    defect.getClosedAt()
            );
        }
    }

    /**
     * Хранит компактный набор данных Diff, передаваемый внутри контура HTTP API agent runtime.
     */
    public record Diff(
            String summary,
            String unifiedDiff,
            List<String> changedFiles,
            List<String> warnings
    ) {
        static Diff from(AgentTaskWorkspaceDiff diff) {
            return new Diff(diff.summary(), diff.unifiedDiff(), diff.changedFiles(), diff.warnings());
        }
    }

    /**
     * Хранит компактный набор данных Merge Gate, передаваемый внутри контура HTTP API agent runtime.
     */
    public record MergeGate(
            UUID workspaceId,
            boolean allowed,
            String nextStatus,
            List<String> passed,
            List<String> blockedReasons,
            Map<String, Object> evidence
    ) {
        static MergeGate from(AgentTaskWorkspaceMergeGateResult result) {
            return new MergeGate(
                    result.workspaceId(),
                    result.allowed(),
                    result.nextStatus() == null ? "" : result.nextStatus().name(),
                    result.passed(),
                    result.blockedReasons(),
                    result.evidence()
            );
        }
    }

    private static Map<String, Object> jsonMap(String value, ObjectMapper objectMapper) {
        if (value == null || value.isBlank()) {
            return Map.of();
        }
        try {
            return AgentRuntimeImmutableMaps.copyNestedStringKeys(objectMapper.readValue(value, MAP_TYPE));
        } catch (Exception ignored) {
            return Map.of("raw", AgentRuntimeRedactor.redactText(value));
        }
    }

    private static List<Object> jsonList(String value, ObjectMapper objectMapper) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        try {
            return List.copyOf(objectMapper.readValue(value, LIST_TYPE));
        } catch (Exception ignored) {
            return List.of(AgentRuntimeRedactor.redactText(value));
        }
    }
}
