package com.svedentsov.qa.knowledge.analysis.domain;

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
@Table("knowledge_analysis_fragments")
public class KnowledgeAnalysisFragment {

    public static final String REVIEW_PENDING = "PENDING";
    public static final String REVIEW_ACCEPTED = "ACCEPTED";
    public static final String REVIEW_REJECTED = "REJECTED";
    public static final String REVIEW_NEEDS_CHANGES = "NEEDS_CHANGES";

    @Id
    private UUID id;
    private UUID runId;
    private UUID knowledgePageId;
    private UUID sourcePageId;
    private UUID sourceFileId;
    private UUID categoryId;
    private String fragmentId;
    private String categoryKey;
    private String fragmentType;
    private String title;
    private String content;
    private String sourcePath;
    private Integer sourceOrder;
    private String sourceSnippet;
    private String contentHash;
    @Builder.Default
    private Boolean testModelSource = true;
    private String priority;
    private Double confidence;
    private Double testabilityScore;
    private Double riskScore;
    @Builder.Default
    private String reviewStatus = REVIEW_PENDING;
    @Builder.Default
    private Json metadataJson = Json.of("{}");
    @Builder.Default
    private Json artifactPayloadJson = Json.of("{}");

    @CreatedDate
    private OffsetDateTime createdAt;

    @LastModifiedDate
    private OffsetDateTime updatedAt;
}
