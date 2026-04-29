package com.svedentsov.qa.agentops.domain.lineage.entity;

import io.r2dbc.postgresql.codec.Json;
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

@Table("agentops_run_lineage_events")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsRunLineageEvent {

    @Id
    private UUID id;

    @Column("run_id")
    private UUID runId;

    @Column("scorecard_id")
    private UUID scorecardId;

    @Column("event_time")
    private OffsetDateTime eventTime;

    @Column("event_type")
    private String eventType;

    @Column("event_status")
    private String eventStatus;

    @Column("raw_signal_code")
    private String rawSignalCode;

    @Column("raw_value")
    private Json rawValue;

    @Column("transformation_rule")
    private String transformationRule;

    @Column("derived_signal_code")
    private String derivedSignalCode;

    @Column("derived_value")
    private BigDecimal derivedValue;

    @Column("metric_code")
    private String metricCode;

    @Column("metric_impact")
    private BigDecimal metricImpact;

    @Column("weight_impact")
    private BigDecimal weightImpact;

    @Column("verdict_impact")
    private BigDecimal verdictImpact;

    @Column("evidence_artifact_id")
    private UUID evidenceArtifactId;

    @Column("payload")
    private Json payload;

    @Column("created_at")
    private OffsetDateTime createdAt;
}
