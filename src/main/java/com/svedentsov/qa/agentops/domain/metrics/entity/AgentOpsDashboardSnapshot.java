package com.svedentsov.qa.agentops.domain.metrics.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Table("agentops_dashboard_snapshots")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsDashboardSnapshot {

    @Id
    private UUID id;

    @Column("dashboard_type")
    private String dashboardType;

    @Column("period_start")
    private OffsetDateTime periodStart;

    @Column("period_end")
    private OffsetDateTime periodEnd;

    @Column("project_id")
    private UUID projectId;

    @Column("granularity")
    private String granularity;

    @Column("payload_json")
    private String payloadJson;

    @Column("generated_at")
    private OffsetDateTime generatedAt;

    @Column("expires_at")
    private OffsetDateTime expiresAt;
}
