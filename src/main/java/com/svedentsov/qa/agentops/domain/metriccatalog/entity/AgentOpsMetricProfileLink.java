package com.svedentsov.qa.agentops.domain.metriccatalog.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

@Table("agentops_metric_profile_links")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsMetricProfileLink {

    @Id
    private UUID id;

    @Column("metric_id")
    private UUID metricId;

    @Column("profile_code")
    private String profileCode;

    @Column("profile_name")
    private String profileName;

    @Column("weight_hint")
    private BigDecimal weightHint;

    @Column("hard_gate_hint")
    private boolean hardGateHint;

    @Column("created_at")
    private OffsetDateTime createdAt;
}
