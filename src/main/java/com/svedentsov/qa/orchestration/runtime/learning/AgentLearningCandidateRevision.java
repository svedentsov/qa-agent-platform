package com.svedentsov.qa.orchestration.runtime.learning;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.time.Instant;
import java.util.UUID;

/** Immutable, content-addressed snapshot used by one or more evaluation runs. */
@Table("agent_learning_candidate_revisions")
public class AgentLearningCandidateRevision {

    @Id
    private UUID id;
    private UUID candidateId;
    private String versionRef;
    private String schemaVersion;
    private String candidateSnapshotJson;
    private String candidateHash;
    private String artifactSchemaVersion;
    private String artifactSnapshotJson;
    private String artifactHash;
    private String artifactVerificationStatus;
    private Instant createdAt;

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getCandidateId() {
        return candidateId;
    }

    public void setCandidateId(UUID candidateId) {
        this.candidateId = candidateId;
    }

    public String getVersionRef() {
        return versionRef;
    }

    public void setVersionRef(String versionRef) {
        this.versionRef = versionRef;
    }

    public String getSchemaVersion() {
        return schemaVersion;
    }

    public void setSchemaVersion(String schemaVersion) {
        this.schemaVersion = schemaVersion;
    }

    public String getCandidateSnapshotJson() {
        return candidateSnapshotJson;
    }

    public void setCandidateSnapshotJson(String candidateSnapshotJson) {
        this.candidateSnapshotJson = candidateSnapshotJson;
    }

    public String getCandidateHash() {
        return candidateHash;
    }

    public void setCandidateHash(String candidateHash) {
        this.candidateHash = candidateHash;
    }

    public String getArtifactSchemaVersion() {
        return artifactSchemaVersion;
    }

    public void setArtifactSchemaVersion(String artifactSchemaVersion) {
        this.artifactSchemaVersion = artifactSchemaVersion;
    }

    public String getArtifactSnapshotJson() {
        return artifactSnapshotJson;
    }

    public void setArtifactSnapshotJson(String artifactSnapshotJson) {
        this.artifactSnapshotJson = artifactSnapshotJson;
    }

    public String getArtifactHash() {
        return artifactHash;
    }

    public void setArtifactHash(String artifactHash) {
        this.artifactHash = artifactHash;
    }

    public String getArtifactVerificationStatus() {
        return artifactVerificationStatus;
    }

    public void setArtifactVerificationStatus(String artifactVerificationStatus) {
        this.artifactVerificationStatus = artifactVerificationStatus;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
