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
@Table("artifact_contracts")
public class ArtifactContract {

    public static final String STATUS_DRAFT = "DRAFT";
    public static final String STATUS_EXPERIMENTAL = "EXPERIMENTAL";
    public static final String STATUS_STABLE = "STABLE";
    public static final String STATUS_DEPRECATED = "DEPRECATED";
    public static final String STATUS_DISABLED = "DISABLED";

    @Id
    private UUID id;
    private String artifactType;
    private String schemaVersion;
    @Builder.Default
    private Json jsonSchemaJson = Json.of("{}");
    private String renderTemplate;
    @Builder.Default
    private Json examplesJson = Json.of("[]");
    @Builder.Default
    private String status = STATUS_STABLE;

    @CreatedDate
    private OffsetDateTime createdAt;

    @LastModifiedDate
    private OffsetDateTime updatedAt;
}
