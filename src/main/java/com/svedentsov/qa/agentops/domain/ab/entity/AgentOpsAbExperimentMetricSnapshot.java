package com.svedentsov.qa.agentops.domain.ab.entity;

import io.r2dbc.postgresql.codec.Json;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

@Table("agentops_ab_experiment_metric_snapshots")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsAbExperimentMetricSnapshot {

    @Id
    private UUID id;

    @Column("experiment_id")
    private UUID experimentId;

    @Column("run_id")
    private UUID runId;

    @Column("metric_code")
    private String metricCode;

    @Column("metric_name")
    private String metricName;

    @Column("unit")
    private String unit;

    @Column("direction")
    private String direction;

    @Column("baseline_value")
    private BigDecimal baselineValue;

    @Column("variant_value")
    private BigDecimal variantValue;

    @Column("delta_value")
    private BigDecimal deltaValue;

    @Column("delta_percent")
    private BigDecimal deltaPercent;

    @Column("baseline_series")
    private Json baselineSeries;

    @Column("variant_series")
    private Json variantSeries;

    @Column("sort_order")
    private int sortOrder;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
