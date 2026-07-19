package com.svedentsov.qa.orchestration.runtime.trajectory;

import io.r2dbc.postgresql.codec.Json;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Устойчивая траектория одного агентского запуска для replay, аудита и UI-диагностики.
 *
 * <p>Запись хранит нормализованные идентификаторы сообщений/задачи, краткие
 * признаки результата и JSON-артефакты trace/replay/eval. Полный runtime-поток
 * перед сохранением проходит через redaction в {@link AgentRuntimeTrajectoryService},
 * поэтому entity не должна обходить сервисный слой.</p>
 */
@Table("agent_runtime_trajectories")
public class AgentRuntimeTrajectory {

    @Id
    private UUID id;
    private UUID sessionId;
    private UUID userMessageId;
    private UUID assistantMessageId;
    private UUID taskId;
    private String interactionMode;
    private String status;
    private int eventCount;
    private String finalEvent;
    private boolean containsError;
    private String userContentHash;
    private String assistantContentHash;
    private Json traceJson;
    private Json replayFixtureJson;
    private Json evalSummaryJson;
    private String executionProvenance;
    private String integrityStatus;
    private String integrityHash;
    private Boolean excludedFromLearning;
    private Instant createdAt;

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getSessionId() {
        return sessionId;
    }

    public void setSessionId(UUID sessionId) {
        this.sessionId = sessionId;
    }

    public UUID getUserMessageId() {
        return userMessageId;
    }

    public void setUserMessageId(UUID userMessageId) {
        this.userMessageId = userMessageId;
    }

    public UUID getAssistantMessageId() {
        return assistantMessageId;
    }

    public void setAssistantMessageId(UUID assistantMessageId) {
        this.assistantMessageId = assistantMessageId;
    }

    public UUID getTaskId() {
        return taskId;
    }

    public void setTaskId(UUID taskId) {
        this.taskId = taskId;
    }

    public String getInteractionMode() {
        return interactionMode;
    }

    public void setInteractionMode(String interactionMode) {
        this.interactionMode = interactionMode;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public int getEventCount() {
        return eventCount;
    }

    public void setEventCount(int eventCount) {
        this.eventCount = eventCount;
    }

    public String getFinalEvent() {
        return finalEvent;
    }

    public void setFinalEvent(String finalEvent) {
        this.finalEvent = finalEvent;
    }

    public boolean isContainsError() {
        return containsError;
    }

    public void setContainsError(boolean containsError) {
        this.containsError = containsError;
    }

    public String getUserContentHash() {
        return userContentHash;
    }

    public void setUserContentHash(String userContentHash) {
        this.userContentHash = userContentHash;
    }

    public String getAssistantContentHash() {
        return assistantContentHash;
    }

    public void setAssistantContentHash(String assistantContentHash) {
        this.assistantContentHash = assistantContentHash;
    }

    public Json getTraceJson() {
        return traceJson;
    }

    public void setTraceJson(Json traceJson) {
        this.traceJson = traceJson;
    }

    public Json getReplayFixtureJson() {
        return replayFixtureJson;
    }

    public void setReplayFixtureJson(Json replayFixtureJson) {
        this.replayFixtureJson = replayFixtureJson;
    }

    public Json getEvalSummaryJson() {
        return evalSummaryJson;
    }

    public void setEvalSummaryJson(Json evalSummaryJson) {
        this.evalSummaryJson = evalSummaryJson;
    }

    public String getExecutionProvenance() {
        return executionProvenance;
    }

    public void setExecutionProvenance(String executionProvenance) {
        this.executionProvenance = executionProvenance;
    }

    public String getIntegrityStatus() {
        return integrityStatus;
    }

    public void setIntegrityStatus(String integrityStatus) {
        this.integrityStatus = integrityStatus;
    }

    public String getIntegrityHash() {
        return integrityHash;
    }

    public void setIntegrityHash(String integrityHash) {
        this.integrityHash = integrityHash;
    }

    public Boolean getExcludedFromLearning() {
        return excludedFromLearning;
    }

    public void setExcludedFromLearning(Boolean excludedFromLearning) {
        this.excludedFromLearning = excludedFromLearning;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
