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
    private Long generation;
    private String phase;
    private Instant availableAt;
    private String claimedBy;
    private UUID claimToken;
    private Instant claimedAt;
    private Instant leaseExpiresAt;
    private Instant heartbeatAt;
    private Integer attemptCount;
    private Integer maxAttempts;
    private Long optimisticVersion;
    private Instant cancelRequestedAt;
    private String cancelRequestedBy;
    private String cancelReasonCode;
    private String reviewerOutputJson;
    private String reviewerOutputHash;
    private UUID evidencePackageId;
    private String evidencePackageHash;
    private String evidenceGateVerdict;
    private String evidenceGateReason;
    private String evidencePolicyVersion;
    private UUID derivedFromReviewId;
    private String derivationKind;
    private String derivationKey;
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

    public Long getGeneration() {
        return generation;
    }

    public void setGeneration(Long generation) {
        this.generation = generation;
    }

    public String getPhase() {
        return phase;
    }

    public void setPhase(String phase) {
        this.phase = phase;
    }

    public Instant getAvailableAt() {
        return availableAt;
    }

    public void setAvailableAt(Instant availableAt) {
        this.availableAt = availableAt;
    }

    public String getClaimedBy() {
        return claimedBy;
    }

    public void setClaimedBy(String claimedBy) {
        this.claimedBy = claimedBy;
    }

    public UUID getClaimToken() {
        return claimToken;
    }

    public void setClaimToken(UUID claimToken) {
        this.claimToken = claimToken;
    }

    public Instant getClaimedAt() {
        return claimedAt;
    }

    public void setClaimedAt(Instant claimedAt) {
        this.claimedAt = claimedAt;
    }

    public Instant getLeaseExpiresAt() {
        return leaseExpiresAt;
    }

    public void setLeaseExpiresAt(Instant leaseExpiresAt) {
        this.leaseExpiresAt = leaseExpiresAt;
    }

    public Instant getHeartbeatAt() {
        return heartbeatAt;
    }

    public void setHeartbeatAt(Instant heartbeatAt) {
        this.heartbeatAt = heartbeatAt;
    }

    public Integer getAttemptCount() {
        return attemptCount;
    }

    public void setAttemptCount(Integer attemptCount) {
        this.attemptCount = attemptCount;
    }

    public Integer getMaxAttempts() {
        return maxAttempts;
    }

    public void setMaxAttempts(Integer maxAttempts) {
        this.maxAttempts = maxAttempts;
    }

    public Long getOptimisticVersion() {
        return optimisticVersion;
    }

    public void setOptimisticVersion(Long optimisticVersion) {
        this.optimisticVersion = optimisticVersion;
    }

    public Instant getCancelRequestedAt() {
        return cancelRequestedAt;
    }

    public void setCancelRequestedAt(Instant cancelRequestedAt) {
        this.cancelRequestedAt = cancelRequestedAt;
    }

    public String getCancelRequestedBy() {
        return cancelRequestedBy;
    }

    public void setCancelRequestedBy(String cancelRequestedBy) {
        this.cancelRequestedBy = cancelRequestedBy;
    }

    public String getCancelReasonCode() {
        return cancelReasonCode;
    }

    public void setCancelReasonCode(String cancelReasonCode) {
        this.cancelReasonCode = cancelReasonCode;
    }

    public String getReviewerOutputJson() {
        return reviewerOutputJson;
    }

    public void setReviewerOutputJson(String reviewerOutputJson) {
        this.reviewerOutputJson = reviewerOutputJson;
    }

    public String getReviewerOutputHash() {
        return reviewerOutputHash;
    }

    public void setReviewerOutputHash(String reviewerOutputHash) {
        this.reviewerOutputHash = reviewerOutputHash;
    }

    public UUID getEvidencePackageId() {
        return evidencePackageId;
    }

    public void setEvidencePackageId(UUID evidencePackageId) {
        this.evidencePackageId = evidencePackageId;
    }

    public String getEvidencePackageHash() {
        return evidencePackageHash;
    }

    public void setEvidencePackageHash(String evidencePackageHash) {
        this.evidencePackageHash = evidencePackageHash;
    }

    public String getEvidenceGateVerdict() {
        return evidenceGateVerdict;
    }

    public void setEvidenceGateVerdict(String evidenceGateVerdict) {
        this.evidenceGateVerdict = evidenceGateVerdict;
    }

    public String getEvidenceGateReason() {
        return evidenceGateReason;
    }

    public void setEvidenceGateReason(String evidenceGateReason) {
        this.evidenceGateReason = evidenceGateReason;
    }

    public String getEvidencePolicyVersion() {
        return evidencePolicyVersion;
    }

    public void setEvidencePolicyVersion(String evidencePolicyVersion) {
        this.evidencePolicyVersion = evidencePolicyVersion;
    }

    public UUID getDerivedFromReviewId() {
        return derivedFromReviewId;
    }

    public void setDerivedFromReviewId(UUID derivedFromReviewId) {
        this.derivedFromReviewId = derivedFromReviewId;
    }

    public String getDerivationKind() {
        return derivationKind;
    }

    public void setDerivationKind(String derivationKind) {
        this.derivationKind = derivationKind;
    }

    public String getDerivationKey() {
        return derivationKey;
    }

    public void setDerivationKey(String derivationKey) {
        this.derivationKey = derivationKey;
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
