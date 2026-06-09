package com.svedentsov.qa.knowledge.artifact.domain;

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

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("artifact_runs")
public class ArtifactRun {

    public static final String STATUS_QUEUED = "QUEUED";
    public static final String STATUS_RUNNING = "RUNNING";
    public static final String STATUS_PREVIEW_READY = "PREVIEW_READY";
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
    private UUID templateId;
    private String artifactType;
    private String idempotencyKey;
    @Builder.Default
    private Json sourceRefsJson = Json.of("[]");
    @Builder.Default
    private Json decompositionRunIdsJson = Json.of("[]");
    @Builder.Default
    private Json selectedFragmentIdsJson = Json.of("[]");
    @Builder.Default
    private Json skillSnapshotJson = Json.of("[]");
    @Builder.Default
    private Json validatorSnapshotJson = Json.of("[]");
    @Builder.Default
    private Json contractSnapshotJson = Json.of("{}");
    @Builder.Default
    private Json requestOptionsJson = Json.of("{}");
    @Builder.Default
    private String status = STATUS_QUEUED;
    private String qualityStatus;
    private Double qualityScore;
    @Builder.Default
    private Long tokenInput = 0L;
    @Builder.Default
    private Long tokenOutput = 0L;
    private BigDecimal costEstimate;
    private String errorMessage;
    private OffsetDateTime startedAt;
    private OffsetDateTime completedAt;
    private String requestedBy;

    @CreatedDate
    private OffsetDateTime createdAt;

    @LastModifiedDate
    private OffsetDateTime updatedAt;
}
