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
@Table("agent_templates")
public class AgentTemplate {

    public static final String SCOPE_GLOBAL = "GLOBAL";
    public static final String SCOPE_SPACE = "SPACE";
    public static final String SCOPE_PROJECT = "PROJECT";

    @Id
    private UUID id;
    private String key;
    private String name;
    private String description;
    private String artifactType;
    @Builder.Default
    private Json inputPolicyJson = Json.of("{}");
    private UUID artifactContractId;
    @Builder.Default
    private Json reviewPolicyJson = Json.of("{}");
    @Builder.Default
    private Json publishPolicyJson = Json.of("{}");
    @Builder.Default
    private Boolean enabled = true;
    @Builder.Default
    private String scopeType = SCOPE_GLOBAL;
    private UUID spaceId;
    private UUID projectId;
    private String createdBy;

    @CreatedDate
    private OffsetDateTime createdAt;

    @LastModifiedDate
    private OffsetDateTime updatedAt;
}
