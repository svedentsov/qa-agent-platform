package com.svedentsov.qa.orchestration.runtime.taskboard;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Временная блокировка агентской задачи конкретным исполнителем.
 *
 * <p>Временная блокировка отделена от самой задачи, потому что она отражает операционное владение
 * и контрольный сигнал активности, а не бизнес-статус. Истечение {@code expiresAt} позволяет безопасно
 * вернуть задачу в обработку после падения исполнителя.</p>
 */
@Table("agent_runtime_task_leases")
public class AgentTaskLease {

    @Id
    private UUID taskId;
    private String workerId;
    private Instant claimedAt;
    private Instant heartbeatAt;
    private Instant expiresAt;
    private Long fencingToken;

    public UUID getTaskId() {
        return taskId;
    }

    public void setTaskId(UUID taskId) {
        this.taskId = taskId;
    }

    public String getWorkerId() {
        return workerId;
    }

    public void setWorkerId(String workerId) {
        this.workerId = workerId;
    }

    public Instant getClaimedAt() {
        return claimedAt;
    }

    public void setClaimedAt(Instant claimedAt) {
        this.claimedAt = claimedAt;
    }

    public Instant getHeartbeatAt() {
        return heartbeatAt;
    }

    public void setHeartbeatAt(Instant heartbeatAt) {
        this.heartbeatAt = heartbeatAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(Instant expiresAt) {
        this.expiresAt = expiresAt;
    }

    public Long getFencingToken() {
        return fencingToken;
    }

    public void setFencingToken(Long fencingToken) {
        this.fencingToken = fencingToken;
    }
}
