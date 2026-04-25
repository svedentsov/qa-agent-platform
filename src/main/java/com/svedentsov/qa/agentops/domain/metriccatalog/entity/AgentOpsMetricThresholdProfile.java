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

@Table("agentops_metric_threshold_profiles")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsMetricThresholdProfile {

    @Id
    private UUID id;

    @Column("metric_id")
    private UUID metricId;

    @Column("profile_code")
    private String profileCode;

    @Column("pass_threshold")
    private BigDecimal passThreshold;

    @Column("warn_threshold")
    private BigDecimal warnThreshold;

    @Column("fail_threshold")
    private BigDecimal failThreshold;

    @Column("hard_gate")
    private boolean hardGate;

    @Column("normalization")
    private String normalization;

    @Column("created_at")
    private OffsetDateTime createdAt;

    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
