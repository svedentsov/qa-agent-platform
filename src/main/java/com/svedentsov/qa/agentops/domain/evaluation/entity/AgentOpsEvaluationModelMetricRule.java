package com.svedentsov.qa.agentops.domain.evaluation.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;
import io.r2dbc.postgresql.codec.Json;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

@Table("agentops_evaluation_model_metric_rules")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsEvaluationModelMetricRule {

    @Id
    private UUID id;

    @Column("model_version_id")
    private UUID modelVersionId;

    @Column("metric_id")
    private UUID metricId;

    @Column("group_id")
    private UUID groupId;

    @Column("weight_percent")
    private BigDecimal weightPercent;

    @Column("min_value")
    private BigDecimal minValue;

    @Column("target_value")
    private BigDecimal targetValue;

    @Column("warn_threshold")
    private BigDecimal warnThreshold;

    @Column("fail_threshold")
    private BigDecimal failThreshold;

    @Column("aggregation")
    private String aggregation;

    @Builder.Default
    @Column("scenario_types")
    private Json scenarioTypes = Json.of("[]");

    @Builder.Default
    @Column("impact_mode")
    private String impactMode = "FULL";

    @Builder.Default
    @Column("impact_weight_factor")
    private BigDecimal impactWeightFactor = BigDecimal.ONE;

    @Builder.Default
    @Column("normalization_enabled")
    private boolean normalizationEnabled = true;

    @Column("normalization_override")
    private String normalizationOverride;

    @Builder.Default
    @Column("is_hard_gate")
    private boolean hardGate = false;

    @Builder.Default
    @Column("hard_gate_mode")
    private String gateMode = "blocking";

    @Builder.Default
    @Column("hard_gate_action")
    private String hardGateAction = "block";

    @Builder.Default
    @Column("severity")
    private String severity = "medium";

    @Column("escalation_target")
    private String escalationTarget;

    @Column("escalation_policy")
    private String escalationPolicy;

    @Column("escalation_sla_minutes")
    private Integer escalationSlaMinutes;

    @Builder.Default
    @Column("is_included")
    private boolean included = true;

    @Builder.Default
    @Column("is_required")
    private boolean required = false;

    @Column("required_reason")
    private String requiredReason;

    @Column("sort_order")
    private int sortOrder;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
