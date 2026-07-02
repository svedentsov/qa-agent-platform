package com.svedentsov.qa.orchestration.runtime.taskboard;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Устойчивая доска агентских задач для одной runtime-сессии или рабочего пространства.
 *
 * <p>Доска является контейнером для задач и служит границей хранения между
 * API/планировщиком и исполнителями. Переходы статусов задач хранятся в
 * {@link AgentTask}, а правила создания и обновления остаются в {@link AgentTaskBoardService}.</p>
 */
@Table("agent_runtime_task_boards")
public class AgentTaskBoard {

    @Id
    private UUID id;
    private String tenantId;
    private UUID projectId;
    private String workspaceId;
    private UUID sessionId;
    private String name;
    private Instant createdAt;
    private Instant updatedAt;

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public String getTenantId() {
        return tenantId;
    }

    public void setTenantId(String tenantId) {
        this.tenantId = tenantId;
    }

    public UUID getProjectId() {
        return projectId;
    }

    public void setProjectId(UUID projectId) {
        this.projectId = projectId;
    }

    public String getWorkspaceId() {
        return workspaceId;
    }

    public void setWorkspaceId(String workspaceId) {
        this.workspaceId = workspaceId;
    }

    public UUID getSessionId() {
        return sessionId;
    }

    public void setSessionId(UUID sessionId) {
        this.sessionId = sessionId;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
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
