package com.svedentsov.qa.orchestration.runtime.postrun;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Описывает вложенный компонент Post Run Review Record, используемый в контуре post-run анализа agent runtime.
 */
@Table("agent_post_run_reviews")
public class PostRunReviewRecord {

    @Id
    private UUID id;
    private UUID trajectoryId;
    private UUID sourceTaskId;
    private String tenantId;
    private String projectId;
    private String workspaceId;
    private String sessionId;
    private String runtimeModeId;
    private String runtimeModeFingerprint;
    private String reviewerVersion;
    private String source;
    private String status;
    private String outcome;
    private String failureType;
    private String failureMessage;
    private String evidenceSummary;
    private String candidateRefsJson;
    private Integer retryCount;
    private Instant nextRetryAt;
    private Instant createdAt;
    private Instant startedAt;
    private Instant completedAt;
    private Instant updatedAt;

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getTrajectoryId() {
        return trajectoryId;
    }

    public void setTrajectoryId(UUID trajectoryId) {
        this.trajectoryId = trajectoryId;
    }

    public UUID getSourceTaskId() {
        return sourceTaskId;
    }

    public void setSourceTaskId(UUID sourceTaskId) {
        this.sourceTaskId = sourceTaskId;
    }

    public String getTenantId() {
        return tenantId;
    }

    public void setTenantId(String tenantId) {
        this.tenantId = tenantId;
    }

    public String getProjectId() {
        return projectId;
    }

    public void setProjectId(String projectId) {
        this.projectId = projectId;
    }

    public String getWorkspaceId() {
        return workspaceId;
    }

    public void setWorkspaceId(String workspaceId) {
        this.workspaceId = workspaceId;
    }

    public String getSessionId() {
        return sessionId;
    }

    public void setSessionId(String sessionId) {
        this.sessionId = sessionId;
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

    public String getReviewerVersion() {
        return reviewerVersion;
    }

    public void setReviewerVersion(String reviewerVersion) {
        this.reviewerVersion = reviewerVersion;
    }

    public String getSource() {
        return source;
    }

    public void setSource(String source) {
        this.source = source;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getOutcome() {
        return outcome;
    }

    public void setOutcome(String outcome) {
        this.outcome = outcome;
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

    public String getEvidenceSummary() {
        return evidenceSummary;
    }

    public void setEvidenceSummary(String evidenceSummary) {
        this.evidenceSummary = evidenceSummary;
    }

    public String getCandidateRefsJson() {
        return candidateRefsJson;
    }

    public void setCandidateRefsJson(String candidateRefsJson) {
        this.candidateRefsJson = candidateRefsJson;
    }

    public Integer getRetryCount() {
        return retryCount;
    }

    public void setRetryCount(Integer retryCount) {
        this.retryCount = retryCount;
    }

    public Instant getNextRetryAt() {
        return nextRetryAt;
    }

    public void setNextRetryAt(Instant nextRetryAt) {
        this.nextRetryAt = nextRetryAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(Instant startedAt) {
        this.startedAt = startedAt;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public void setCompletedAt(Instant completedAt) {
        this.completedAt = completedAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }
}
