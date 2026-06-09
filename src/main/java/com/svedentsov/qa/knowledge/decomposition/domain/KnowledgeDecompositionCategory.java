package com.svedentsov.qa.knowledge.decomposition.domain;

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
@Table("knowledge_decomposition_categories")
public class KnowledgeDecompositionCategory {

    public static final String SCOPE_GLOBAL = "GLOBAL";
    public static final String SCOPE_SPACE = "SPACE";
    public static final String SCOPE_PROJECT = "PROJECT";

    @Id
    private UUID id;
    private String key;
    private String name;
    private String description;
    private String formationRules;
    @Builder.Default
    private Json outputTemplateJson = Json.of("{}");
    @Builder.Default
    private Json validationRulesJson = Json.of("{}");
    @Builder.Default
    private Json matchingHintsJson = Json.of("{}");
    @Builder.Default
    private Json examplesJson = Json.of("[]");
    private String defaultFragmentType;
    private String defaultRequirementType;
    private String defaultPriority;
    @Builder.Default
    private Boolean enabled = true;
    @Builder.Default
    private Integer sortOrder = 0;
    @Builder.Default
    private String scopeType = SCOPE_GLOBAL;
    private UUID spaceId;
    private UUID projectId;

    @CreatedDate
    private OffsetDateTime createdAt;

    @LastModifiedDate
    private OffsetDateTime updatedAt;
}
