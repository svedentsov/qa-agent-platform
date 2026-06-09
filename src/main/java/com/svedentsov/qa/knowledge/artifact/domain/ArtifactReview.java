package com.svedentsov.qa.knowledge.artifact.domain;

import io.r2dbc.postgresql.codec.Json;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("artifact_reviews")
public class ArtifactReview {

    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_APPROVED = "APPROVED";
    public static final String STATUS_REJECTED = "REJECTED";
    public static final String STATUS_NEEDS_CHANGES = "NEEDS_CHANGES";

    @Id
    private UUID id;
    private UUID artifactId;
    private UUID runId;
    private String reviewStatus;
    private String reviewer;
    private String comment;
    @Builder.Default
    private Json metadataJson = Json.of("{}");

    @CreatedDate
    private OffsetDateTime createdAt;
}
