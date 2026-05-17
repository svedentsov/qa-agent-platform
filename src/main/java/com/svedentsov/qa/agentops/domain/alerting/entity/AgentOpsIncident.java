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

@Table("agentops_incidents")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsIncident {

    @Id
    private UUID id;

    @Column("incident_key")
    private String incidentKey;

    @Column("alert_id")
    private UUID alertId;

    @Column("project_id")
    private UUID projectId;

    @Column("model_version_id")
    private UUID modelVersionId;

    @Column("severity")
    private String severity;

    @Column("status")
    private String status;

    @Column("title")
    private String title;

    @Column("summary")
    private String summary;

    @Column("owner_team")
    private String ownerTeam;

    @Column("assigned_to")
    private String assignedTo;

    @Column("details")
    private Json details;

    @Column("opened_at")
    private OffsetDateTime openedAt;

    @Column("acknowledged_at")
    private OffsetDateTime acknowledgedAt;

    @Column("resolved_at")
    private OffsetDateTime resolvedAt;

    @Column("created_at")
    private OffsetDateTime createdAt;

    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
