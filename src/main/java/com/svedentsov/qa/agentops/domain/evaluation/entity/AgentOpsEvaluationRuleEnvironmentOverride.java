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

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

@Table("agentops_evaluation_rule_environment_overrides")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsEvaluationRuleEnvironmentOverride {

    @Id
    private UUID id;

    @Column("model_version_id")
    private UUID modelVersionId;

    @Column("rule_id")
    private UUID ruleId;

    @Builder.Default
    @Column("rule_kind")
    private String ruleKind = "metric";

    @Column("environment")
    private String environment;

    @Column("weight_percent")
    private BigDecimal weightPercent;

    @Column("warn_threshold")
    private BigDecimal warnThreshold;

    @Column("fail_threshold")
    private BigDecimal failThreshold;

    @Column("is_hard_gate")
    private Boolean hardGate;

    @Column("hard_gate_mode")
    private String gateMode;

    @Column("hard_gate_action")
    private String hardGateAction;

    @Column("severity")
    private String severity;

    @Column("escalation_target")
    private String escalationTarget;

    @Column("escalation_policy")
    private String escalationPolicy;

    @Column("escalation_sla_minutes")
    private Integer escalationSlaMinutes;

    @Column("updated_by")
    private String updatedBy;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
