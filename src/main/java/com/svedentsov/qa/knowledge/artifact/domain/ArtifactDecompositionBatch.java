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

import java.time.OffsetDateTime;
import java.util.UUID;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("artifact_decomposition_batches")
public class ArtifactDecompositionBatch {

    public static final String STATUS_QUEUED = "QUEUED";
    public static final String STATUS_RUNNING = "RUNNING";
    public static final String STATUS_COMPLETED = "COMPLETED";
    public static final String STATUS_NEEDS_REVIEW = "NEEDS_REVIEW";
    public static final String STATUS_COMPLETED_WITH_ERRORS = "COMPLETED_WITH_ERRORS";
    public static final String STATUS_CANCELLED = "CANCELLED";

    @Id
    private UUID id;
    private UUID sourcePageId;
    private String sourcePageTitle;
    private String sourceContentHash;
    private UUID decompositionRunId;
    private String idempotencyKey;
    @Builder.Default
    private String status = STATUS_QUEUED;
    @Builder.Default
    private Integer totalRuns = 0;
    @Builder.Default
    private Integer queuedRuns = 0;
    @Builder.Default
    private Integer runningRuns = 0;
    @Builder.Default
    private Integer previewReadyRuns = 0;
    @Builder.Default
    private Integer needsReviewRuns = 0;
    @Builder.Default
    private Integer failedRuns = 0;
    @Builder.Default
    private Integer cancelledRuns = 0;
    @Builder.Default
    private Json runIdsJson = Json.of("[]");
    @Builder.Default
    private Json optionsJson = Json.of("{}");
    private String requestedBy;
    private OffsetDateTime startedAt;
    private OffsetDateTime completedAt;

    @CreatedDate
    private OffsetDateTime createdAt;

    @LastModifiedDate
    private OffsetDateTime updatedAt;
}
