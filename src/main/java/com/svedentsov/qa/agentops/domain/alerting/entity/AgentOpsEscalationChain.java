package com.svedentsov.qa.agentops.domain.alerting.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Table("agentops_escalation_chains")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsEscalationChain {

    @Id
    private UUID id;

    @Column("code")
    private String code;

    @Column("name")
    private String name;

    @Column("description")
    private String description;

    @Column("project_id")
    private UUID projectId;

    @Column("model_version_id")
    private UUID modelVersionId;

    @Column("owner_team")
    private String ownerTeam;

    @Column("primary_channel")
    private String primaryChannel;

    @Column("is_primary")
    private boolean primary;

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
