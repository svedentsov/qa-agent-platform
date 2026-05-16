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

@Table("agentops_alert_event_actions")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsAlertEventAction {

    @Id
    private UUID id;

    @Column("alert_id")
    private UUID alertId;

    @Column("action_type")
    private String actionType;

    @Column("action_status")
    private String actionStatus;

    @Column("actor")
    private String actor;

    @Column("comment")
    private String comment;

    @Builder.Default
    @Column("details")
    private Json details = Json.of("{}");

    @Column("created_at")
    private OffsetDateTime createdAt;
}
