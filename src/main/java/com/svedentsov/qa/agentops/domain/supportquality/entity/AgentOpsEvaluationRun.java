package com.svedentsov.qa.agentops.domain.supportquality.entity;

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

@Table("agentops_evaluation_runs")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsEvaluationRun {

    @Id
    private UUID id;

    @Column("package_id")
    private UUID packageId;

    @Column("model_version_id")
    private UUID modelVersionId;

    @Column("project_id")
    private UUID projectId;

    @Column("environment")
    private String environment;

    @Column("agent_name")
    private String agentName;

    @Column("agent_level")
    private String agentLevel;

    @Column("status")
    private String status;

    @Column("scorecard_id")
    private UUID scorecardId;

    @Column("total_score")
    private BigDecimal totalScore;

    @Column("verdict")
    private String verdict;

    @Column("language")
    private String language;

    @Column("model_name")
    private String modelName;

    @Column("temperature")
    private BigDecimal temperature;

    @Column("scenario_builder_draft_id")
    private UUID scenarioBuilderDraftId;

    @Column("dialog_ref")
    private String dialogRef;

    @Column("log_ref")
    private String logRef;

    @Column("created_by")
    private String createdBy;

    @Column("started_at")
    private OffsetDateTime startedAt;

    @Column("completed_at")
    private OffsetDateTime completedAt;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
