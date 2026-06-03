package com.svedentsov.qa.knowledge.decomposition.domain;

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
@Table("knowledge_decomposition_runs")
public class KnowledgeDecompositionRun {

    public static final String STATUS_QUEUED = "QUEUED";
    public static final String STATUS_RUNNING = "RUNNING";
    public static final String STATUS_COMPLETED = "COMPLETED";
    public static final String STATUS_FAILED = "FAILED";
    public static final String STATUS_CANCELLED = "CANCELLED";
    public static final String SOURCE_TYPE_FILE = "FILE";
    public static final String SOURCE_TYPE_PAGE = "PAGE";

    @Id
    private UUID id;
    private UUID fileId;
    @Builder.Default
    private String sourceType = SOURCE_TYPE_FILE;
    private UUID sourceId;
    private UUID spaceId;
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
    private OffsetDateTime startedAt;
    private OffsetDateTime completedAt;

    @CreatedDate
    private OffsetDateTime createdAt;

    @LastModifiedDate
    private OffsetDateTime updatedAt;
}
