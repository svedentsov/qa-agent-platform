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

@Table("agentops_alert_rule_metadata")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsAlertRuleMetadata {

    @Id
    private UUID id;

    @Column("project_id")
    private UUID projectId;

    @Column("source_type")
    private String sourceType;

    @Column("source_rule_id")
    private UUID sourceRuleId;

    @Column("source_code")
    private String sourceCode;

    @Column("display_name")
    private String displayName;

    @Column("description")
    private String description;

    @Column("condition_label")
    private String conditionLabel;

    @Column("severity")
    private String severity;

    @Column("routing_target")
    private String routingTarget;

    @Column("confirmation_required")
    private boolean confirmationRequired;

    @Column("escalation_delay_minutes")
    private int escalationDelayMinutes;

    @Column("escalation_chain_id")
    private UUID escalationChainId;

    @Column("owner_team")
    private String ownerTeam;

    @Builder.Default
    @Column("notification_channels")
    private Json notificationChannels = Json.of("[]");

    @Builder.Default
    @Column("action_codes")
    private Json actionCodes = Json.of("[]");

    @Column("is_active")
    private boolean active;

    @Column("created_by")
    private String createdBy;

    @Column("updated_by")
    private String updatedBy;

    @Column("created_at")
    private OffsetDateTime createdAt;

    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
