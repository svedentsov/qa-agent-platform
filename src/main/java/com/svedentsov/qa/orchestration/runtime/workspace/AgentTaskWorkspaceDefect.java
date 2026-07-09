package com.svedentsov.qa.orchestration.runtime.workspace;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Описывает вложенный компонент Agent Task Workspace Defect, используемый в контуре рабочих областей agent runtime.
 */
@Table("agent_task_workspace_defects")
public class AgentTaskWorkspaceDefect {

    @Id
    private UUID id;
    private UUID workspaceId;
    private String scenarioId;
    private String severity;
    private AgentTaskWorkspaceDefectStatus status;
    private String observed;
    private String expected;
    private String fixSummary;
    private String retestStatus;
    private String evidenceJson;
    private String routeStepId;
    private String assignedAgentId;
    private Instant createdAt;
    private Instant updatedAt;
    private Instant closedAt;

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public void setWorkspaceId(UUID workspaceId) {
        this.workspaceId = workspaceId;
    }

    public String getScenarioId() {
        return scenarioId;
    }

    public void setScenarioId(String scenarioId) {
        this.scenarioId = scenarioId;
    }

    public String getSeverity() {
        return severity;
    }

    public void setSeverity(String severity) {
        this.severity = severity;
    }

    public AgentTaskWorkspaceDefectStatus getStatus() {
        return status;
    }

    public void setStatus(AgentTaskWorkspaceDefectStatus status) {
        this.status = status;
    }

    public String getObserved() {
        return observed;
    }

    public void setObserved(String observed) {
        this.observed = observed;
    }

    public String getExpected() {
        return expected;
    }

    public void setExpected(String expected) {
        this.expected = expected;
    }

    public String getFixSummary() {
        return fixSummary;
    }

    public void setFixSummary(String fixSummary) {
        this.fixSummary = fixSummary;
    }

    public String getRetestStatus() {
        return retestStatus;
    }

    public void setRetestStatus(String retestStatus) {
        this.retestStatus = retestStatus;
    }

    public String getEvidenceJson() {
        return evidenceJson;
    }

    public void setEvidenceJson(String evidenceJson) {
        this.evidenceJson = evidenceJson;
    }

    public String getRouteStepId() {
        return routeStepId;
    }

    public void setRouteStepId(String routeStepId) {
        this.routeStepId = routeStepId;
    }

    public String getAssignedAgentId() {
        return assignedAgentId;
    }

    public void setAssignedAgentId(String assignedAgentId) {
        this.assignedAgentId = assignedAgentId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }

    public Instant getClosedAt() {
        return closedAt;
    }

    public void setClosedAt(Instant closedAt) {
        this.closedAt = closedAt;
    }
}
