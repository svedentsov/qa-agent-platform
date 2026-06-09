package com.svedentsov.qa.knowledge.decomposition.domain;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import io.r2dbc.postgresql.codec.Json;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.math.BigDecimal;
import java.util.UUID;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("knowledge_decomposition_runs")
public class KnowledgeDecompositionRun {

    public static final String STATUS_QUEUED = "QUEUED";
    public static final String STATUS_RUNNING = "RUNNING";
    public static final String STATUS_COMPLETED = "COMPLETED";
    public static final String STATUS_FAILED = "FAILED";
    public static final String STATUS_CANCELLED = "CANCELLED";
    public static final String SOURCE_TYPE_FILE = "FILE";
    public static final String SOURCE_TYPE_PAGE = "PAGE";
    public static final String RUN_MODE_PREVIEW = "PREVIEW";
    public static final String RUN_MODE_PERSIST = "PERSIST";
    public static final String RUN_MODE_REGENERATE = "REGENERATE";
    public static final String RUN_MODE_GENERATE_DRAFTS = "GENERATE_DRAFTS";
    public static final String RUN_MODE_REVIEW_ONLY = "REVIEW_ONLY";
    public static final String QUALITY_PASS = "PASS";
    public static final String QUALITY_PASS_WITH_WARNINGS = "PASS_WITH_WARNINGS";
    public static final String QUALITY_REQUIRES_REVIEW = "REQUIRES_REVIEW";
    public static final String QUALITY_FAIL = "FAIL";

    @Id
    private UUID id;
    private UUID fileId;
    @Builder.Default
    private String sourceType = SOURCE_TYPE_FILE;
    private UUID sourceId;
    private UUID spaceId;
    private UUID profileId;
    private UUID profileVersionId;
    @Builder.Default
    private String runMode = RUN_MODE_PERSIST;
    @Builder.Default
    private Boolean previewOnly = false;
    @Builder.Default
    private Boolean generateDrafts = false;
    @Builder.Default
    private Json configJson = Json.of("{}");
    @Builder.Default
    private String status = STATUS_QUEUED;
    private String requestedBy;
    @Builder.Default
    private Integer totalFragments = 0;
    @Builder.Default
    private Integer createdCount = 0;
    @Builder.Default
    private Integer updatedCount = 0;
    @Builder.Default
    private Integer skippedCount = 0;
    @Builder.Default
    private Integer errorCount = 0;
    private String errorMessage;
    private String qualityStatus;
    private Double qualityScore;
    @Builder.Default
    private Long tokenInput = 0L;
    @Builder.Default
    private Long tokenOutput = 0L;
    private BigDecimal llmCostEstimate;
    private OffsetDateTime startedAt;
    private OffsetDateTime completedAt;
    private OffsetDateTime cancelledAt;
    private String approvedBy;
    private OffsetDateTime approvedAt;

    @CreatedDate
    private OffsetDateTime createdAt;

    @LastModifiedDate
    private OffsetDateTime updatedAt;
}
