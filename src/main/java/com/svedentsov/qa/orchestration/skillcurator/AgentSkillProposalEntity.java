package com.svedentsov.qa.orchestration.skillcurator;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * R2DBC-сущность proposal, которое проходит review перед записью в библиотеку skills.
 */
@Table("agent_skill_proposals")
public class AgentSkillProposalEntity {

    @Id
    private UUID id;
    private UUID candidateId;
    private String action;
    private String status;
    private UUID targetSkillId;
    private UUID targetSkillVersionId;
    private String targetSkillSlug;
    private String title;
    private String summary;
    private String proposedSkillMd;
    private String diffText;
    private String scoreJson;
    private String reviewJson;
    private String provenanceJson;
    private String safetyJson;
    private String duplicatesJson;
    private String metadataJson;
    private UUID finalSkillId;
    private UUID finalSkillVersionId;
    private Instant createdAt;
    private Instant updatedAt;
    private Instant decidedAt;
    private String decidedBy;
    private String decisionReason;
    private Instant appliedAt;

    UUID getId() {
        return id;
    }

    void setId(UUID id) {
        this.id = id;
    }

    UUID getCandidateId() {
        return candidateId;
    }

    void setCandidateId(UUID candidateId) {
        this.candidateId = candidateId;
    }

    String getAction() {
        return action;
    }

    void setAction(String action) {
        this.action = action;
    }

    String getStatus() {
        return status;
    }

    void setStatus(String status) {
        this.status = status;
    }

    UUID getTargetSkillId() {
        return targetSkillId;
    }

    void setTargetSkillId(UUID targetSkillId) {
        this.targetSkillId = targetSkillId;
    }

    UUID getTargetSkillVersionId() {
        return targetSkillVersionId;
    }

    void setTargetSkillVersionId(UUID targetSkillVersionId) {
        this.targetSkillVersionId = targetSkillVersionId;
    }

    String getTargetSkillSlug() {
        return targetSkillSlug;
    }

    void setTargetSkillSlug(String targetSkillSlug) {
        this.targetSkillSlug = targetSkillSlug;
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

    String getProposedSkillMd() {
        return proposedSkillMd;
    }

    void setProposedSkillMd(String proposedSkillMd) {
        this.proposedSkillMd = proposedSkillMd;
    }

    String getDiffText() {
        return diffText;
    }

    void setDiffText(String diffText) {
        this.diffText = diffText;
    }

    String getScoreJson() {
        return scoreJson;
    }

    void setScoreJson(String scoreJson) {
        this.scoreJson = scoreJson;
    }

    String getReviewJson() {
        return reviewJson;
    }

    void setReviewJson(String reviewJson) {
        this.reviewJson = reviewJson;
    }

    String getProvenanceJson() {
        return provenanceJson;
    }

    void setProvenanceJson(String provenanceJson) {
        this.provenanceJson = provenanceJson;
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

    String getMetadataJson() {
        return metadataJson;
    }

    void setMetadataJson(String metadataJson) {
        this.metadataJson = metadataJson;
    }

    UUID getFinalSkillId() {
        return finalSkillId;
    }

    void setFinalSkillId(UUID finalSkillId) {
        this.finalSkillId = finalSkillId;
    }

    UUID getFinalSkillVersionId() {
        return finalSkillVersionId;
    }

    void setFinalSkillVersionId(UUID finalSkillVersionId) {
        this.finalSkillVersionId = finalSkillVersionId;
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

    Instant getDecidedAt() {
        return decidedAt;
    }

    void setDecidedAt(Instant decidedAt) {
        this.decidedAt = decidedAt;
    }

    String getDecidedBy() {
        return decidedBy;
    }

    void setDecidedBy(String decidedBy) {
        this.decidedBy = decidedBy;
    }

    String getDecisionReason() {
        return decisionReason;
    }

    void setDecisionReason(String decisionReason) {
        this.decisionReason = decisionReason;
    }

    Instant getAppliedAt() {
        return appliedAt;
    }

    void setAppliedAt(Instant appliedAt) {
        this.appliedAt = appliedAt;
    }
}
