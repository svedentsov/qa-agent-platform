package com.svedentsov.qa.orchestration.runtime.learning;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Persisted candidate for a future learning mutation. The row is an audit and
 * evaluation boundary; active skills, memory and prompts are not changed by
 * creating it.
 */
@Table("agent_learning_candidates")
public class AgentLearningCandidate {

    @Id
    private UUID id;
    private String candidateType;
    private String status;
    private String gateVerdict;
    private String tenantId;
    private UUID projectId;
    private String workspaceId;
    private UUID sessionId;
    private UUID sourceProposalId;
    private UUID sourceTrajectoryId;
    private UUID sourceExecutionId;
    private String sourceAgent;
    private String targetRef;
    private String runtimeModeId;
    private String summary;
    private String rationale;
    private String patchJson;
    private String riskJson;
    private String evaluationSummaryJson;
    private String promotedRef;
    private String rollbackRef;
    private Instant createdAt;
    private Instant updatedAt;
    private Instant decidedAt;
    private String decidedBy;
    private String decisionReason;
    private String integrityStatus;
    private String integrityReason;
    private Boolean excludedFromLearning;
    private UUID evidencePackageId;
    private String evidencePackageHash;
    private String evidenceItemIdsJson;
    private String candidateSchemaVersion;
    private UUID frozenCandidateRevisionId;
    private String frozenCandidateVersionRef;
    private String frozenCandidateHash;
    private String frozenArtifactHash;

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public String getCandidateType() {
        return candidateType;
    }

    public void setCandidateType(String candidateType) {
        this.candidateType = candidateType;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getGateVerdict() {
        return gateVerdict;
    }

    public void setGateVerdict(String gateVerdict) {
        this.gateVerdict = gateVerdict;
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

    public UUID getSourceProposalId() {
        return sourceProposalId;
    }

    public void setSourceProposalId(UUID sourceProposalId) {
        this.sourceProposalId = sourceProposalId;
    }

    public UUID getSourceTrajectoryId() {
        return sourceTrajectoryId;
    }

    public void setSourceTrajectoryId(UUID sourceTrajectoryId) {
        this.sourceTrajectoryId = sourceTrajectoryId;
    }

    public UUID getSourceExecutionId() {
        return sourceExecutionId;
    }

    public void setSourceExecutionId(UUID sourceExecutionId) {
        this.sourceExecutionId = sourceExecutionId;
    }

    public String getSourceAgent() {
        return sourceAgent;
    }

    public void setSourceAgent(String sourceAgent) {
        this.sourceAgent = sourceAgent;
    }

    public String getTargetRef() {
        return targetRef;
    }

    public void setTargetRef(String targetRef) {
        this.targetRef = targetRef;
    }

    public String getRuntimeModeId() {
        return runtimeModeId;
    }

    public void setRuntimeModeId(String runtimeModeId) {
        this.runtimeModeId = runtimeModeId;
    }

    public String getSummary() {
        return summary;
    }

    public void setSummary(String summary) {
        this.summary = summary;
    }

    public String getRationale() {
        return rationale;
    }

    public void setRationale(String rationale) {
        this.rationale = rationale;
    }

    public String getPatchJson() {
        return patchJson;
    }

    public void setPatchJson(String patchJson) {
        this.patchJson = patchJson;
    }

    public String getRiskJson() {
        return riskJson;
    }

    public void setRiskJson(String riskJson) {
        this.riskJson = riskJson;
    }

    public String getEvaluationSummaryJson() {
        return evaluationSummaryJson;
    }

    public void setEvaluationSummaryJson(String evaluationSummaryJson) {
        this.evaluationSummaryJson = evaluationSummaryJson;
    }

    public String getPromotedRef() {
        return promotedRef;
    }

    public void setPromotedRef(String promotedRef) {
        this.promotedRef = promotedRef;
    }

    public String getRollbackRef() {
        return rollbackRef;
    }

    public void setRollbackRef(String rollbackRef) {
        this.rollbackRef = rollbackRef;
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

    public Instant getDecidedAt() {
        return decidedAt;
    }

    public void setDecidedAt(Instant decidedAt) {
        this.decidedAt = decidedAt;
    }

    public String getDecidedBy() {
        return decidedBy;
    }

    public void setDecidedBy(String decidedBy) {
        this.decidedBy = decidedBy;
    }

    public String getDecisionReason() {
        return decisionReason;
    }

    public void setDecisionReason(String decisionReason) {
        this.decisionReason = decisionReason;
    }

    public String getIntegrityStatus() {
        return integrityStatus;
    }

    public void setIntegrityStatus(String integrityStatus) {
        this.integrityStatus = integrityStatus;
    }

    public String getIntegrityReason() {
        return integrityReason;
    }

    public void setIntegrityReason(String integrityReason) {
        this.integrityReason = integrityReason;
    }

    public Boolean getExcludedFromLearning() {
        return excludedFromLearning;
    }

    public void setExcludedFromLearning(Boolean excludedFromLearning) {
        this.excludedFromLearning = excludedFromLearning;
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

    public String getEvidenceItemIdsJson() {
        return evidenceItemIdsJson;
    }

    public void setEvidenceItemIdsJson(String evidenceItemIdsJson) {
        this.evidenceItemIdsJson = evidenceItemIdsJson;
    }

    public String getCandidateSchemaVersion() {
        return candidateSchemaVersion;
    }

    public void setCandidateSchemaVersion(String candidateSchemaVersion) {
        this.candidateSchemaVersion = candidateSchemaVersion;
    }

    public UUID getFrozenCandidateRevisionId() {
        return frozenCandidateRevisionId;
    }

    public void setFrozenCandidateRevisionId(UUID frozenCandidateRevisionId) {
        this.frozenCandidateRevisionId = frozenCandidateRevisionId;
    }

    public String getFrozenCandidateVersionRef() {
        return frozenCandidateVersionRef;
    }

    public void setFrozenCandidateVersionRef(String frozenCandidateVersionRef) {
        this.frozenCandidateVersionRef = frozenCandidateVersionRef;
    }

    public String getFrozenCandidateHash() {
        return frozenCandidateHash;
    }

    public void setFrozenCandidateHash(String frozenCandidateHash) {
        this.frozenCandidateHash = frozenCandidateHash;
    }

    public String getFrozenArtifactHash() {
        return frozenArtifactHash;
    }

    public void setFrozenArtifactHash(String frozenArtifactHash) {
        this.frozenArtifactHash = frozenArtifactHash;
    }
}
