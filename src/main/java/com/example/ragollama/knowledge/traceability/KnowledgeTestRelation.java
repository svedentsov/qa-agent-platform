package com.example.ragollama.knowledge.traceability;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

/**
 * Сущность для связи документов базы знаний с тест-кейсами
 */
@Table("knowledge_test_relations")
public class KnowledgeTestRelation {

    @Id
    private UUID id;

    @Column("knowledge_page_id")
    private UUID knowledgePageId;

    @Column("test_case_id")
    private UUID testCaseId;

    @Column("relation_type")
    private String relationType = "covers";

    @Column("confidence_score")
    private Float confidenceScore = 1.0f;

    @Column("created_by_ai")
    private Boolean createdByAi = false;

    @Column("metadata")
    private Map<String, Object> metadata;

    @Column("created_at")
    private LocalDateTime createdAt;

    @Column("updated_at")
    private LocalDateTime updatedAt;

    public KnowledgeTestRelation() {
    }

    public KnowledgeTestRelation(UUID knowledgePageId, UUID testCaseId, String relationType) {
        this.knowledgePageId = knowledgePageId;
        this.testCaseId = testCaseId;
        this.relationType = relationType;
        this.createdAt = LocalDateTime.now();
        this.updatedAt = LocalDateTime.now();
    }

    // Getters and Setters
    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getKnowledgePageId() {
        return knowledgePageId;
    }

    public void setKnowledgePageId(UUID knowledgePageId) {
        this.knowledgePageId = knowledgePageId;
    }

    public UUID getTestCaseId() {
        return testCaseId;
    }

    public void setTestCaseId(UUID testCaseId) {
        this.testCaseId = testCaseId;
    }

    public String getRelationType() {
        return relationType;
    }

    public void setRelationType(String relationType) {
        this.relationType = relationType;
    }

    public Float getConfidenceScore() {
        return confidenceScore;
    }

    public void setConfidenceScore(Float confidenceScore) {
        this.confidenceScore = confidenceScore;
    }

    public Boolean getCreatedByAi() {
        return createdByAi;
    }

    public void setCreatedByAi(Boolean createdByAi) {
        this.createdByAi = createdByAi;
    }

    public Map<String, Object> getMetadata() {
        return metadata;
    }

    public void setMetadata(Map<String, Object> metadata) {
        this.metadata = metadata;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }

    // Типы связей
    public static final String RELATION_COVERS = "covers";
    public static final String RELATION_VALIDATES = "validates";
    public static final String RELATION_REFERENCES = "references";
    public static final String RELATION_DEPENDS_ON = "depends_on";
}
