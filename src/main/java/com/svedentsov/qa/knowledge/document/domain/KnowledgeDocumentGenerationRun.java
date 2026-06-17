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
@Table("knowledge_document_generation_runs")
public class KnowledgeDocumentGenerationRun {

    public static final String SOURCE_TYPE_FILE = "FILE";
    public static final String SOURCE_TYPE_PAGE = "PAGE";

    public static final String STATUS_RUNNING = "RUNNING";
    public static final String STATUS_NEEDS_REVIEW = "NEEDS_REVIEW";
    public static final String STATUS_APPROVED = "APPROVED";
    public static final String STATUS_PUBLISHED = "PUBLISHED";
    public static final String STATUS_FAILED = "FAILED";
    public static final String STATUS_CANCELLED = "CANCELLED";

    public static final String QUALITY_PASS = "PASS";
    public static final String QUALITY_PASS_WITH_WARNINGS = "PASS_WITH_WARNINGS";
    public static final String QUALITY_REQUIRES_REVIEW = "REQUIRES_REVIEW";
    public static final String QUALITY_FAIL = "FAIL";

    @Id
    private UUID id;
    private String recipeKey;
    private Integer recipeVersion;
    @Builder.Default
    private Json recipeSnapshotJson = Json.of("{}");
    private String sourceType;
    private UUID sourceId;
    private String sourceTitle;
    @Builder.Default
    private Json optionsJson = Json.of("{}");
    @Builder.Default
    private String status = STATUS_RUNNING;
    @Builder.Default
    private String qualityStatus = QUALITY_REQUIRES_REVIEW;
    @Builder.Default
    private Integer totalItems = 0;
    @Builder.Default
    private Integer draftItems = 0;
    @Builder.Default
    private Integer approvedItems = 0;
    @Builder.Default
    private Integer publishedItems = 0;
    @Builder.Default
    private Integer failedItems = 0;
    private String requestedBy;
    private String errorMessage;
    private OffsetDateTime startedAt;
    private OffsetDateTime completedAt;

    @CreatedDate
    private OffsetDateTime createdAt;

    @LastModifiedDate
    private OffsetDateTime updatedAt;
}
