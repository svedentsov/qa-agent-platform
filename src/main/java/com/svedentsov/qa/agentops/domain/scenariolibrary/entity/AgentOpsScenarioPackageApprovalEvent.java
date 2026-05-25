package com.svedentsov.qa.agentops.domain.scenariolibrary.entity;

import io.r2dbc.postgresql.codec.Json;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Table("agentops_scenario_package_approval_events")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsScenarioPackageApprovalEvent {

    @Id
    private UUID id;

    @Column("package_id")
    private UUID packageId;

    @Column("from_approval_status")
    private String fromApprovalStatus;

    @Column("to_approval_status")
    private String toApprovalStatus;

    @Column("lifecycle_status")
    private String lifecycleStatus;

    @Column("actor")
    private String actor;

    @Column("comment")
    private String comment;

    @Column("reason_code")
    private String reasonCode;

    @Column("sla_due_at")
    private OffsetDateTime slaDueAt;

    @Column("metadata")
    private Json metadata;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;
}
