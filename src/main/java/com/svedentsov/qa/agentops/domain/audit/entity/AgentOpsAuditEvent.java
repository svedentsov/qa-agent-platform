package com.svedentsov.qa.agentops.domain.audit.entity;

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

@Table("agentops_audit_events")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsAuditEvent {

    @Id
    private UUID id;

    @Column("project_id")
    private UUID projectId;

    @Column("entity_type")
    private String entityType;

    @Column("entity_id")
    private UUID entityId;

    @Column("action")
    private String action;

    @Column("actor")
    private String actor;

    @Column("details")
    private Json details;

    @Column("created_at")
    private OffsetDateTime createdAt;
}
