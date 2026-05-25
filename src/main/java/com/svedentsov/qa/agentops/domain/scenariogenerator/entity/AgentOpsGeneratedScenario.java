package com.svedentsov.qa.agentops.domain.scenariogenerator.entity;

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

@Table("agentops_generated_scenarios")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsGeneratedScenario {

    @Id
    private UUID id;

    @Column("generation_run_id")
    private UUID generationRunId;

    @Column("package_scenario_id")
    private UUID packageScenarioId;

    @Column("project_id")
    private UUID projectId;

    @Column("agent_id")
    private String agentId;

    @Column("agent_name")
    private String agentName;

    @Column("agent_level")
    private String agentLevel;

    @Column("title")
    private String title;

    @Column("description")
    private String description;

    @Column("scenario_type")
    private String scenarioType;

    @Column("priority")
    private String priority;

    @Column("lifecycle_status")
    private String lifecycleStatus;

    @Column("confidence_score")
    private BigDecimal confidenceScore;

    @Column("duplicate_score")
    private BigDecimal duplicateScore;

    @Column("duplicate_count")
    private int duplicateCount;

    @Column("coverage_delta_percent")
    private BigDecimal coverageDeltaPercent;

    @Column("estimated_cost_usd")
    private BigDecimal estimatedCostUsd;

    @Column("estimated_duration_seconds")
    private BigDecimal estimatedDurationSeconds;

    @Column("requires_human_approval")
    private boolean requiresHumanApproval;

    @Column("manual_approval_status")
    private String manualApprovalStatus;

    @Column("input_payload")
    private Json inputPayload;

    @Column("expected_outcome")
    private Json expectedOutcome;

    @Column("checked_metrics")
    private Json checkedMetrics;

    @Column("pass_criteria")
    private Json passCriteria;

    @Column("negative_variants_count")
    private int negativeVariantsCount;

    @Column("edge_cases_count")
    private int edgeCasesCount;

    @Column("tags")
    private Json tags;

    @Column("risk_tags")
    private Json riskTags;

    @Column("source_refs")
    private Json sourceRefs;

    @Column("sort_score")
    private BigDecimal sortScore;

    @Column("created_by")
    private String createdBy;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
