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
@Table("artifact_validators")
public class ArtifactValidator {

    @Id
    private UUID id;
    private String key;
    private String name;
    private String description;
    private String validatorType;
    @Builder.Default
    private String severity = ArtifactValidationResult.SEVERITY_MEDIUM;
    @Builder.Default
    private Boolean blocking = false;
    @Builder.Default
    private Json ruleConfigJson = Json.of("{}");
    @Builder.Default
    private Json inputContractJson = Json.of("{}");
    @Builder.Default
    private String status = ArtifactContract.STATUS_STABLE;
    @Builder.Default
    private String scopeType = AgentTemplate.SCOPE_GLOBAL;
    private UUID spaceId;
    private UUID projectId;

    @CreatedDate
    private OffsetDateTime createdAt;

    @LastModifiedDate
    private OffsetDateTime updatedAt;
}
