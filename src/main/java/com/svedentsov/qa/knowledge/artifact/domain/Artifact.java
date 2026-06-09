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
@Table("artifacts")
public class Artifact {

    public static final String STATUS_DRAFT = "DRAFT";
    public static final String STATUS_NEEDS_REVIEW = "NEEDS_REVIEW";
    public static final String STATUS_APPROVED = "APPROVED";
    public static final String STATUS_PUBLISHED = "PUBLISHED";
    public static final String STATUS_REJECTED = "REJECTED";
    public static final String STATUS_DEPRECATED = "DEPRECATED";

    @Id
    private UUID id;
    private UUID runId;
    private UUID templateId;
    private String artifactType;
    private String title;
    @Builder.Default
    private String status = STATUS_DRAFT;
    @Builder.Default
    private Json payloadJson = Json.of("{}");
    private String renderedMarkdown;
    private UUID targetKnowledgePageId;
    private String createdBy;

    @CreatedDate
    private OffsetDateTime createdAt;

    @LastModifiedDate
    private OffsetDateTime updatedAt;
}
