package com.svedentsov.qa.agentops.domain.metrics.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;
import io.r2dbc.postgresql.codec.Json;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

@Table("agentops_metric_results")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsMetricResult {

    @Id
    private UUID id;

    @Column("scorecard_id")
    private UUID scorecardId;

    @Column("model_version_id")
    private UUID modelVersionId;

    @Column("project_id")
    private UUID projectId;

    @Column("agent_name")
    private String agentName;

    @Column("metric_code")
    private String metricCode;

    @Column("metric_name")
    private String metricName;

    @Column("group_code")
    private String groupCode;

    @Column("group_name")
    private String groupName;

    @Column("raw_value")
    private BigDecimal rawValue;

    @Column("normalized_score")
    private BigDecimal normalizedScore;

    @Column("weight_percent")
    private BigDecimal weightPercent;

    @Column("contribution")
    private BigDecimal contribution;

    @Column("status")
    private String status;

    @Column("hard_gate")
    private boolean hardGate;

    @Column("collector_type")
    private String collectorType;

    @Column("source_confidence")
    private BigDecimal sourceConfidence;

    @Column("missing_data_reason")
    private String missingDataReason;

    @Column("provenance")
    private Json provenance;

    @Column("period_start")
    private OffsetDateTime periodStart;

    @Column("period_end")
    private OffsetDateTime periodEnd;

    @Column("calculated_at")
    private OffsetDateTime calculatedAt;
}
