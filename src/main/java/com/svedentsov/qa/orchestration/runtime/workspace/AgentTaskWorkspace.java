package com.svedentsov.qa.orchestration.runtime.workspace;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Описывает вложенный компонент Agent Task Workspace, используемый в контуре рабочих областей agent runtime.
 */
@Table("agent_task_workspaces")
public class AgentTaskWorkspace {

    @Id
    private UUID id;
    private UUID taskBoardId;
    private UUID taskId;
    private String taskTitle;
    private AgentTaskWorkspaceStatus status;
    private String repoRoot;
    private String worktreePath;
    private String baseRef;
    private String branchName;
    private String runtimeModeId;
    private String runtimeModeFingerprint;
    private String runtimeProfileStatus;
    private String runtimeProfileJson;
    private String createdBy;
    private UUID lastRunId;
    private UUID agentRouteId;
    private String routeStatus;
    private String agentRouteJson;
    private String worktreeLifecycleJson;
    private Boolean cleanupRequired;
    private String failureType;
    private String failureMessage;
    private String warningsJson;
    private Instant createdAt;
    private Instant updatedAt;

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getTaskBoardId() {
        return taskBoardId;
    }

    public void setTaskBoardId(UUID taskBoardId) {
        this.taskBoardId = taskBoardId;
    }

    public UUID getTaskId() {
        return taskId;
    }

    public void setTaskId(UUID taskId) {
        this.taskId = taskId;
    }

    public String getTaskTitle() {
        return taskTitle;
    }

    public void setTaskTitle(String taskTitle) {
        this.taskTitle = taskTitle;
    }

    public AgentTaskWorkspaceStatus getStatus() {
        return status;
    }

    public void setStatus(AgentTaskWorkspaceStatus status) {
        this.status = status;
    }

    public String getRepoRoot() {
        return repoRoot;
    }

    public void setRepoRoot(String repoRoot) {
        this.repoRoot = repoRoot;
    }

    public String getWorktreePath() {
        return worktreePath;
    }

    public void setWorktreePath(String worktreePath) {
        this.worktreePath = worktreePath;
    }

    public String getBaseRef() {
        return baseRef;
    }

    public void setBaseRef(String baseRef) {
        this.baseRef = baseRef;
    }

    public String getBranchName() {
        return branchName;
    }

    public void setBranchName(String branchName) {
        this.branchName = branchName;
    }

    public String getRuntimeModeId() {
        return runtimeModeId;
    }

    public void setRuntimeModeId(String runtimeModeId) {
        this.runtimeModeId = runtimeModeId;
    }

    public String getRuntimeModeFingerprint() {
        return runtimeModeFingerprint;
    }

    public void setRuntimeModeFingerprint(String runtimeModeFingerprint) {
        this.runtimeModeFingerprint = runtimeModeFingerprint;
    }

    public String getRuntimeProfileStatus() {
        return runtimeProfileStatus;
    }

    public void setRuntimeProfileStatus(String runtimeProfileStatus) {
        this.runtimeProfileStatus = runtimeProfileStatus;
    }

    public String getRuntimeProfileJson() {
        return runtimeProfileJson;
    }

    public void setRuntimeProfileJson(String runtimeProfileJson) {
        this.runtimeProfileJson = runtimeProfileJson;
    }

    public String getCreatedBy() {
        return createdBy;
    }

    public void setCreatedBy(String createdBy) {
        this.createdBy = createdBy;
    }

    public UUID getLastRunId() {
        return lastRunId;
    }

    public void setLastRunId(UUID lastRunId) {
        this.lastRunId = lastRunId;
    }

    public UUID getAgentRouteId() {
        return agentRouteId;
    }

    public void setAgentRouteId(UUID agentRouteId) {
        this.agentRouteId = agentRouteId;
    }

    public String getRouteStatus() {
        return routeStatus;
    }

    public void setRouteStatus(String routeStatus) {
        this.routeStatus = routeStatus;
    }

    public String getAgentRouteJson() {
        return agentRouteJson;
    }

    public void setAgentRouteJson(String agentRouteJson) {
        this.agentRouteJson = agentRouteJson;
    }

    public String getWorktreeLifecycleJson() {
        return worktreeLifecycleJson;
    }

    public void setWorktreeLifecycleJson(String worktreeLifecycleJson) {
        this.worktreeLifecycleJson = worktreeLifecycleJson;
    }

    public Boolean getCleanupRequired() {
        return cleanupRequired;
    }

    public void setCleanupRequired(Boolean cleanupRequired) {
        this.cleanupRequired = cleanupRequired;
    }

    public String getFailureType() {
        return failureType;
    }

    public void setFailureType(String failureType) {
        this.failureType = failureType;
    }

    public String getFailureMessage() {
        return failureMessage;
    }

    public void setFailureMessage(String failureMessage) {
        this.failureMessage = failureMessage;
    }

    public String getWarningsJson() {
        return warningsJson;
    }

    public void setWarningsJson(String warningsJson) {
        this.warningsJson = warningsJson;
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
}
