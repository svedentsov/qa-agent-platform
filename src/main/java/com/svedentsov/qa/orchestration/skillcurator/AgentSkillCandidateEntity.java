package com.svedentsov.qa.orchestration.skillcurator;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * R2DBC-сущность недоверенного кандидата навыка с JSON-полями evidence/safety/score.
 */
@Table("agent_skill_candidates")
public class AgentSkillCandidateEntity {

    @Id
    private UUID id;
    private String title;
    private String summary;
    private String proposedBody;
    private String source;
    private String status;
    private UUID sourceTrajectoryId;
    private UUID sourceTaskId;
    private UUID sourceSessionId;
    private String projectId;
    private String domain;
    private String proposedScopeJson;
    private String evidenceJson;
    private String safetyJson;
    private String duplicatesJson;
    private String scoreJson;
    private String metadataJson;
    private Instant createdAt;
    private Instant updatedAt;

    UUID getId() {
        return id;
    }

    void setId(UUID id) {
        this.id = id;
    }

    String getTitle() {
        return title;
    }

    void setTitle(String title) {
        this.title = title;
    }

    String getSummary() {
        return summary;
    }

    void setSummary(String summary) {
        this.summary = summary;
    }

    String getProposedBody() {
        return proposedBody;
    }

    void setProposedBody(String proposedBody) {
        this.proposedBody = proposedBody;
    }

    String getSource() {
        return source;
    }

    void setSource(String source) {
        this.source = source;
    }

    String getStatus() {
        return status;
    }

    void setStatus(String status) {
        this.status = status;
    }

    UUID getSourceTrajectoryId() {
        return sourceTrajectoryId;
    }

    void setSourceTrajectoryId(UUID sourceTrajectoryId) {
        this.sourceTrajectoryId = sourceTrajectoryId;
    }

    UUID getSourceTaskId() {
        return sourceTaskId;
    }

    void setSourceTaskId(UUID sourceTaskId) {
        this.sourceTaskId = sourceTaskId;
    }

    UUID getSourceSessionId() {
        return sourceSessionId;
    }

    void setSourceSessionId(UUID sourceSessionId) {
        this.sourceSessionId = sourceSessionId;
    }

    String getProjectId() {
        return projectId;
    }

    void setProjectId(String projectId) {
        this.projectId = projectId;
    }

    String getDomain() {
        return domain;
    }

    void setDomain(String domain) {
        this.domain = domain;
    }

    String getProposedScopeJson() {
        return proposedScopeJson;
    }

    void setProposedScopeJson(String proposedScopeJson) {
        this.proposedScopeJson = proposedScopeJson;
    }

    String getEvidenceJson() {
        return evidenceJson;
    }

    void setEvidenceJson(String evidenceJson) {
        this.evidenceJson = evidenceJson;
    }

    String getSafetyJson() {
        return safetyJson;
    }

    void setSafetyJson(String safetyJson) {
        this.safetyJson = safetyJson;
    }

    String getDuplicatesJson() {
        return duplicatesJson;
    }

    void setDuplicatesJson(String duplicatesJson) {
        this.duplicatesJson = duplicatesJson;
    }

    String getScoreJson() {
        return scoreJson;
    }

    void setScoreJson(String scoreJson) {
        this.scoreJson = scoreJson;
    }

    String getMetadataJson() {
        return metadataJson;
    }

    void setMetadataJson(String metadataJson) {
        this.metadataJson = metadataJson;
    }

    Instant getCreatedAt() {
        return createdAt;
    }

    void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    Instant getUpdatedAt() {
        return updatedAt;
    }

    void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }
}
