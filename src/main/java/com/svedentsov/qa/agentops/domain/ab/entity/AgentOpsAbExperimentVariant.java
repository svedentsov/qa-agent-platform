package com.svedentsov.qa.agentops.domain.ab.entity;

import io.r2dbc.postgresql.codec.Json;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Table("agentops_ab_experiment_variants")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsAbExperimentVariant {

    @Id
    private UUID id;

    @Column("experiment_id")
    private UUID experimentId;

    @Column("role")
    private String role;

    @Column("label")
    private String label;

    @Column("version_label")
    private String versionLabel;

    @Column("model_version_id")
    private UUID modelVersionId;

    @Column("prompt_id")
    private UUID promptId;

    @Column("prompt_version")
    private String promptVersion;

    @Column("prompt_title")
    private String promptTitle;

    @Column("prompt_content")
    private String promptContent;

    @Column("prompt_variables")
    private Json promptVariables;

    @Column("author_name")
    private String authorName;

    @Column("token_count")
    private int tokenCount;

    @Column("is_primary")
    private boolean primaryVariant;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
