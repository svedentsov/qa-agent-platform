package com.svedentsov.qa.agentops.domain.evaluation.entity;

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

@Table("agentops_evaluation_model_versions")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsEvaluationModelVersion {

    @Id
    private UUID id;

    @Column("model_id")
    private UUID modelId;

    @Column("source_version_id")
    private UUID sourceVersionId;

    @Column("version")
    private String version;

    @Column("status")
    private String status;

    @Column("formula")
    private String formula;

    @Column("normalization_config")
    private Json normalizationConfig;

    @Column("verdict_thresholds")
    private Json verdictThresholds;

    @Column("profile_policy_settings")
    private Json profilePolicySettings;

    @Column("created_by")
    private String createdBy;

    @Column("published_at")
    private OffsetDateTime publishedAt;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
