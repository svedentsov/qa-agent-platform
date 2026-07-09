package com.svedentsov.qa.orchestration.skillcurator;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * R2DBC-сущность audit-события Curator: extraction, review decision, dry-run или apply.
 */
@Table("agent_skill_curator_audit_events")
public class AgentSkillCuratorAuditEvent {

    @Id
    private UUID id;
    private String eventType;
    private UUID candidateId;
    private UUID proposalId;
    private String actor;
    private String detailsJson;
    private Instant createdAt;

    UUID getId() {
        return id;
    }

    void setId(UUID id) {
        this.id = id;
    }

    String getEventType() {
        return eventType;
    }

    void setEventType(String eventType) {
        this.eventType = eventType;
    }

    UUID getCandidateId() {
        return candidateId;
    }

    void setCandidateId(UUID candidateId) {
        this.candidateId = candidateId;
    }

    UUID getProposalId() {
        return proposalId;
    }

    void setProposalId(UUID proposalId) {
        this.proposalId = proposalId;
    }

    String getActor() {
        return actor;
    }

    void setActor(String actor) {
        this.actor = actor;
    }

    String getDetailsJson() {
        return detailsJson;
    }

    void setDetailsJson(String detailsJson) {
        this.detailsJson = detailsJson;
    }

    Instant getCreatedAt() {
        return createdAt;
    }

    void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
