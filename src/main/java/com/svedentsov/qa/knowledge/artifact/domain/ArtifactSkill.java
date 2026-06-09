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
@Table("artifact_skills")
public class ArtifactSkill {

    public static final String TYPE_EXTRACTION = "EXTRACTION";
    public static final String TYPE_FORMATION = "FORMATION";
    public static final String TYPE_FORMATTING = "FORMATTING";
    public static final String TYPE_DOMAIN_RULE = "DOMAIN_RULE";
    public static final String TYPE_CITATION = "CITATION";
    public static final String TYPE_PUBLISHING = "PUBLISHING";

    @Id
    private UUID id;
    private String key;
    private String name;
    private String description;
    private String skillType;
    @Builder.Default
    private Json inputContractJson = Json.of("{}");
    @Builder.Default
    private Json outputContractJson = Json.of("{}");
    @Builder.Default
    private String status = ArtifactContract.STATUS_DRAFT;
    @Builder.Default
    private String scopeType = AgentTemplate.SCOPE_GLOBAL;
    private UUID spaceId;
    private UUID projectId;

    @CreatedDate
    private OffsetDateTime createdAt;

    @LastModifiedDate
    private OffsetDateTime updatedAt;
}
