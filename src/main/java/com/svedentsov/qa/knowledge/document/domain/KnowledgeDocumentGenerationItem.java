package com.svedentsov.qa.knowledge.document.domain;

import io.r2dbc.postgresql.codec.Json;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("knowledge_document_generation_items")
public class KnowledgeDocumentGenerationItem {

    public static final String REVIEW_DRAFT = "DRAFT";
    public static final String REVIEW_CHANGES_REQUESTED = "CHANGES_REQUESTED";
    public static final String REVIEW_APPROVED = "APPROVED";
    public static final String REVIEW_PUBLISHED = "PUBLISHED";

    @Id
    private UUID id;
    private UUID runId;
    private String outputKey;
    private String title;
    @Builder.Default
    private Json payloadJson = Json.of("{}");
    @Builder.Default
    private String renderedMarkdown = "";
    @Builder.Default
    private Json citationsJson = Json.of("[]");
    @Builder.Default
    private Json validationResultsJson = Json.of("[]");
    @Builder.Default
    private String reviewStatus = REVIEW_DRAFT;
    @Builder.Default
    private String qualityStatus = KnowledgeDocumentGenerationRun.QUALITY_REQUIRES_REVIEW;
    private UUID targetKnowledgePageId;
    private String errorMessage;

    @CreatedDate
    private OffsetDateTime createdAt;

    @LastModifiedDate
    private OffsetDateTime updatedAt;
}
