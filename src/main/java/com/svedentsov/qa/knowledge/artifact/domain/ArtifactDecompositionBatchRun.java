package com.svedentsov.qa.knowledge.artifact.domain;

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
@Table("artifact_decomposition_batch_runs")
public class ArtifactDecompositionBatchRun {

    @Id
    private UUID id;
    private UUID batchId;
    private UUID templateId;
    private String templateKey;
    private String templateName;
    private String artifactType;
    private Integer ordinal;
    private UUID runId;
    @Builder.Default
    private String status = ArtifactRun.STATUS_QUEUED;
    private String errorMessage;

    @CreatedDate
    private OffsetDateTime createdAt;

    @LastModifiedDate
    private OffsetDateTime updatedAt;
}
