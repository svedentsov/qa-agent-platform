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
@Table("artifact_revisions")
public class ArtifactRevision {

    public static final String CHANGE_GENERATED = "GENERATED";
    public static final String CHANGE_MANUAL_EDIT = "MANUAL_EDIT";
    public static final String CHANGE_REVALIDATED = "REVALIDATED";
    public static final String CHANGE_PUBLISHED = "PUBLISHED";
    public static final String CHANGE_DEPRECATED = "DEPRECATED";

    @Id
    private UUID id;
    private UUID artifactId;
    private UUID runId;
    private Integer revisionNumber;
    private String changeType;
    private String title;
    @Builder.Default
    private Json payloadJson = Json.of("{}");
    private String renderedMarkdown;
    @Builder.Default
    private Json diffSummaryJson = Json.of("{}");
    private String createdBy;

    @CreatedDate
    private OffsetDateTime createdAt;
}
