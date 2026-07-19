package com.svedentsov.qa.orchestration.runtime.workspace;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Authority;

import java.util.Map;
import java.util.UUID;

/**
 * Описывает вложенный компонент Agent Task Workspace Requests, используемый в контуре рабочих областей agent runtime.
 */
public final class AgentTaskWorkspaceRequests {

    private AgentTaskWorkspaceRequests() {
    }

    /**
     * Хранит компактный набор данных Create Workspace, передаваемый внутри контура рабочих областей agent runtime.
     */
    public record CreateWorkspace(
        UUID taskBoardId,
        UUID taskId,
        String taskTitle,
        String repoRoot,
        String baseRef,
        String runtimeModeId,
        String actor,
        String reason
    ) {
    }

    /**
     * Хранит компактный набор данных Workspace Command, передаваемый внутри контура рабочих областей agent runtime.
     */
    public record WorkspaceCommand(
        String actor,
        String reason,
        Map<String, Object> evidence,
        Authority journeyAuthority
    ) {
        public WorkspaceCommand {
            evidence = AgentRuntimeImmutableMaps.copyNestedNullableValues(evidence);
        }

        public WorkspaceCommand(String actor, String reason, Map<String, Object> evidence) {
            this(actor, reason, evidence, null);
        }
    }

    /**
     * Хранит компактный набор данных Record Check, передаваемый внутри контура рабочих областей agent runtime.
     */
    public record RecordCheck(
        String checkType,
        String command,
        AgentTaskWorkspaceCheckStatus status,
        Integer exitCode,
        String summary,
        String logRef,
        String routeStepId,
        String assignedAgentId,
        UUID runId,
        Map<String, Object> evidence
    ) {
        public RecordCheck {
            evidence = AgentRuntimeImmutableMaps.copyNestedNullableValues(evidence);
        }
    }

    /**
     * Хранит компактный набор данных Record Defect, передаваемый внутри контура рабочих областей agent runtime.
     */
    public record RecordDefect(
        String scenarioId,
        String severity,
        String observed,
        String expected,
        String routeStepId,
        String assignedAgentId,
        UUID runId,
        Map<String, Object> evidence
    ) {
        public RecordDefect {
            evidence = AgentRuntimeImmutableMaps.copyNestedNullableValues(evidence);
        }
    }

    /**
     * Хранит компактный набор данных Record Route Artifact, передаваемый внутри контура рабочих областей agent runtime.
     */
    public record RecordRouteArtifact(
        String routeStepId,
        String assignedAgentId,
        UUID runId,
        String artifactType,
        String summary,
        Map<String, Object> evidence
    ) {
        public RecordRouteArtifact {
            evidence = AgentRuntimeImmutableMaps.copyNestedNullableValues(evidence);
        }
    }

    /**
     * Хранит компактный набор данных Retest Defect, передаваемый внутри контура рабочих областей agent runtime.
     */
    public record RetestDefect(
        String fixSummary,
        String summary,
        UUID runId,
        String executionReceiptId,
        Map<String, Object> evidence
    ) {
        public RetestDefect {
            evidence = AgentRuntimeImmutableMaps.copyNestedNullableValues(evidence);
        }
    }
}
