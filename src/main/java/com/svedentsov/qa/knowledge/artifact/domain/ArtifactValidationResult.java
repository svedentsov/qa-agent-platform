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
@Table("artifact_validation_results")
public class ArtifactValidationResult {

    public static final String STATUS_PASS = "PASS";
    public static final String STATUS_WARN = "WARN";
    public static final String STATUS_FAIL = "FAIL";
    public static final String STATUS_SKIPPED = "SKIPPED";
    public static final String STATUS_ERROR = "ERROR";

    public static final String SEVERITY_LOW = "LOW";
    public static final String SEVERITY_MEDIUM = "MEDIUM";
    public static final String SEVERITY_HIGH = "HIGH";
    public static final String SEVERITY_CRITICAL = "CRITICAL";

    @Id
    private UUID id;
    private UUID runId;
    private UUID artifactId;
    private String validatorKey;
    private String status;
    private String severity;
    @Builder.Default
    private Boolean blocking = false;
    private String fieldPath;
    private String message;
    private String suggestedFix;
    @Builder.Default
    private Json evidenceJson = Json.of("{}");
    @Builder.Default
    private Json metadataJson = Json.of("{}");

    @CreatedDate
    private OffsetDateTime createdAt;
}
