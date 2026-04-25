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

@Table("agentops_metric_source_links")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsMetricSourceLink {

    @Id
    private UUID id;

    @Column("metric_id")
    private UUID metricId;

    @Column("source_id")
    private UUID sourceId;

    @Column("role")
    private String role;

    @Column("confidence")
    private BigDecimal confidence;

    @Column("created_at")
    private OffsetDateTime createdAt;
}
