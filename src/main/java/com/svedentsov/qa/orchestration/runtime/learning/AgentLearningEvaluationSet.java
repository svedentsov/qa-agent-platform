package com.svedentsov.qa.orchestration.runtime.learning;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.time.Instant;
import java.util.UUID;

/** Frozen evaluation-only example set, kept separate from candidate evidence. */
@Table("agent_learning_evaluation_sets")
public class AgentLearningEvaluationSet {

    @Id
    private UUID id;
    private UUID candidateRevisionId;
    private String versionRef;
    private String evaluatorVersion;
    private String tenantId;
    private UUID projectId;
    private String workspaceId;
    private UUID sessionId;
    private String runtimeModeId;
    private String snapshotJson;
    private String snapshotHash;
    private int exampleCount;
    private String trainingReferencesJson;
    private String trainingReferencesHash;
    private Instant createdAt;

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getCandidateRevisionId() {
        return candidateRevisionId;
    }

    public void setCandidateRevisionId(UUID candidateRevisionId) {
        this.candidateRevisionId = candidateRevisionId;
    }

    public String getVersionRef() {
        return versionRef;
    }

    public void setVersionRef(String versionRef) {
        this.versionRef = versionRef;
    }

    public String getEvaluatorVersion() {
        return evaluatorVersion;
    }

    public void setEvaluatorVersion(String evaluatorVersion) {
        this.evaluatorVersion = evaluatorVersion;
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

    public String getRuntimeModeId() {
        return runtimeModeId;
    }

    public void setRuntimeModeId(String runtimeModeId) {
        this.runtimeModeId = runtimeModeId;
    }

    public String getSnapshotJson() {
        return snapshotJson;
    }

    public void setSnapshotJson(String snapshotJson) {
        this.snapshotJson = snapshotJson;
    }

    public String getSnapshotHash() {
        return snapshotHash;
    }

    public void setSnapshotHash(String snapshotHash) {
        this.snapshotHash = snapshotHash;
    }

    public int getExampleCount() {
        return exampleCount;
    }

    public void setExampleCount(int exampleCount) {
        this.exampleCount = exampleCount;
    }

    public String getTrainingReferencesJson() {
        return trainingReferencesJson;
    }

    public void setTrainingReferencesJson(String trainingReferencesJson) {
        this.trainingReferencesJson = trainingReferencesJson;
    }

    public String getTrainingReferencesHash() {
        return trainingReferencesHash;
    }

    public void setTrainingReferencesHash(String trainingReferencesHash) {
        this.trainingReferencesHash = trainingReferencesHash;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
