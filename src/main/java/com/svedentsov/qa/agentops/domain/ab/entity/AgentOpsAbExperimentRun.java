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

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

@Table("agentops_ab_experiment_runs")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsAbExperimentRun {

    @Id
    private UUID id;

    @Column("experiment_id")
    private UUID experimentId;

    @Column("baseline_evaluation_run_id")
    private UUID baselineEvaluationRunId;

    @Column("variant_evaluation_run_id")
    private UUID variantEvaluationRunId;

    @Column("status")
    private String status;

    @Column("progress_percent")
    private BigDecimal progressPercent;

    @Column("started_at")
    private OffsetDateTime startedAt;

    @Column("completed_at")
    private OffsetDateTime completedAt;

    @Column("created_by")
    private String createdBy;

    @Column("summary")
    private Json summary;

    @Column("error_message")
    private String errorMessage;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
