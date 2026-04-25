package com.svedentsov.qa.agentops.domain.evaluation.entity;

import io.r2dbc.postgresql.codec.Json;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

@Table("agentops_model_validation_runs")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsModelValidationRun {

    @Id
    private UUID id;

    @Column("model_version_id")
    private UUID modelVersionId;

    @Column("run_type")
    private String runType;

    @Column("status")
    private String status;

    @Column("total_weight_percent")
    private BigDecimal totalWeightPercent;

    @Column("total_score")
    private BigDecimal totalScore;

    @Column("verdict")
    private String verdict;

    @Column("issues")
    private Json issues;

    @Column("details")
    private Json details;

    @Column("created_by")
    private String createdBy;

    @Column("created_at")
    private OffsetDateTime createdAt;
}
