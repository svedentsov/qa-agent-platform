package com.svedentsov.qa.agentops.domain.alerting.entity;

import io.r2dbc.postgresql.codec.Json;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Table("agent_alerts")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentAlert {

    @Id
    private UUID id;

    @Column("alert_type")
    private String alertType;

    @Column("severity")
    private String severity;

    @Column("project_id")
    private UUID projectId;

    @Column("model_version_id")
    private UUID modelVersionId;

    @Column("scorecard_id")
    private UUID scorecardId;

    @Column("run_id")
    private UUID runId;

    @Column("source_type")
    private String sourceType;

    @Column("source_rule_id")
    private UUID sourceRuleId;

    @Column("source_code")
    private String sourceCode;

    @Column("agent_id")
    private String agentId;

    @Column("agent_name")
    private String agentName;

    @Column("title")
    private String title;

    @Column("message")
    private String message;

    @Column("details")
    private Json details;

    @Column("metric_name")
    private String metricName;

    @Column("metric_value")
    private Double metricValue;

    @Column("threshold_value")
    private Double thresholdValue;

    @Column("routing_target")
    private String routingTarget;

    @Column("owner_team")
    private String ownerTeam;

    @Column("assigned_to")
    private String assignedTo;

    @Column("escalation_chain_id")
    private UUID escalationChainId;

    @Column("escalation_step_number")
    private int escalationStepNumber;

    @Column("next_escalation_at")
    private OffsetDateTime nextEscalationAt;

    @Column("last_escalated_at")
    private OffsetDateTime lastEscalatedAt;

    @Column("escalation_completed")
    private boolean escalationCompleted;

    @Column("snoozed_until")
    private OffsetDateTime snoozedUntil;

    @Column("dedupe_key")
    private String dedupeKey;

    @Builder.Default
    @Column("notification_channels")
    private Json notificationChannels = Json.of("[]");

    @Builder.Default
    @Column("action_codes")
    private Json actionCodes = Json.of("[]");

    @Column("status")
    private String status;

    @Column("acknowledged_at")
    private OffsetDateTime acknowledgedAt;

    @Column("acknowledged_by")
    private String acknowledgedBy;

    @Column("resolved_at")
    private OffsetDateTime resolvedAt;

    @Column("resolved_by")
    private String resolvedBy;

    @Column("triggered_at")
    private OffsetDateTime triggeredAt;

    @Column("created_at")
    private OffsetDateTime createdAt;

    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
