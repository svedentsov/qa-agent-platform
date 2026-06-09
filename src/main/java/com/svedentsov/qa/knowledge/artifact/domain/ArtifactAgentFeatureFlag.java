package com.svedentsov.qa.knowledge.artifact.domain;

import io.r2dbc.postgresql.codec.Json;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("artifact_agent_feature_flags")
public class ArtifactAgentFeatureFlag {

    @Id
    private String key;
    @Builder.Default
    private Boolean enabled = false;
    private String description;
    @Builder.Default
    private Json metadataJson = Json.of("{}");

    @LastModifiedDate
    private OffsetDateTime updatedAt;
}
