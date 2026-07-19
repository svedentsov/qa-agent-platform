package com.svedentsov.qa.orchestration.runtime.taskboard;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Устойчивая запись отдельной агентской задачи внутри доски задач.
 *
 * <p>Сущность фиксирует входную полезную нагрузку, результат, назначенного исполнителя,
 * статус и диагностические поля для повторного входа. Временное владение вынесено в
 * {@link AgentTaskLease}, чтобы состояние задачи не смешивалось с временной
 * блокировкой конкретного исполнителя.</p>
 */
@Table("agent_runtime_tasks")
public class AgentTask {

    @Id
    private UUID id;
    private UUID boardId;
    private UUID parentTaskId;
    private AgentTaskStatus status;
    private String assignedAgent;
    private String capabilityProfile;
    private String inputPayload;
    private String resultPayload;
    private Integer failureCount;
    private Long claimVersion;
    private String blockedReason;
    private String traceId;
    private Instant createdAt;
    private Instant updatedAt;

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getBoardId() {
        return boardId;
    }

    public void setBoardId(UUID boardId) {
        this.boardId = boardId;
    }

    public UUID getParentTaskId() {
        return parentTaskId;
    }

    public void setParentTaskId(UUID parentTaskId) {
        this.parentTaskId = parentTaskId;
    }

    public AgentTaskStatus getStatus() {
        return status;
    }

    public void setStatus(AgentTaskStatus status) {
        this.status = status;
    }

    public String getAssignedAgent() {
        return assignedAgent;
    }

    public void setAssignedAgent(String assignedAgent) {
        this.assignedAgent = assignedAgent;
    }

    public String getCapabilityProfile() {
        return capabilityProfile;
    }

    public void setCapabilityProfile(String capabilityProfile) {
        this.capabilityProfile = capabilityProfile;
    }

    public String getInputPayload() {
        return inputPayload;
    }

    public void setInputPayload(String inputPayload) {
        this.inputPayload = inputPayload;
    }

    public String getResultPayload() {
        return resultPayload;
    }

    public void setResultPayload(String resultPayload) {
        this.resultPayload = resultPayload;
    }

    public Integer getFailureCount() {
        return failureCount;
    }

    public void setFailureCount(Integer failureCount) {
        this.failureCount = failureCount;
    }

    public Long getClaimVersion() {
        return claimVersion;
    }

    public void setClaimVersion(Long claimVersion) {
        this.claimVersion = claimVersion;
    }

    public String getBlockedReason() {
        return blockedReason;
    }

    public void setBlockedReason(String blockedReason) {
        this.blockedReason = blockedReason;
    }

    public String getTraceId() {
        return traceId;
    }

    public void setTraceId(String traceId) {
        this.traceId = traceId;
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
