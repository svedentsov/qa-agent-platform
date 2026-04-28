package com.svedentsov.qa.agentops.domain.sourcehealth.entity;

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

@Table("agentops_source_health_snapshots")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsSourceHealthSnapshot {

    @Id
    private UUID id;

    @Column("source_id")
    private UUID sourceId;

    @Column("period_start")
    private OffsetDateTime periodStart;

    @Column("period_end")
    private OffsetDateTime periodEnd;

    @Column("environment")
    private String environment;

    @Column("signals_count")
    private Long signalsCount;

    @Column("metrics_used_count")
    private Integer metricsUsedCount;

    @Column("completeness_percent")
    private BigDecimal completenessPercent;

    @Column("freshness_p95_seconds")
    private BigDecimal freshnessP95Seconds;

    @Column("error_rate_percent")
    private BigDecimal errorRatePercent;

    @Column("drift_level")
    private String driftLevel;

    @Column("schema_version")
    private String schemaVersion;

    @Column("last_sync_at")
    private OffsetDateTime lastSyncAt;

    @Column("risk_level")
    private String riskLevel;

    @Column("health_score")
    private BigDecimal healthScore;

    @Column("details")
    private Json details;

    @Column("calculated_at")
    private OffsetDateTime calculatedAt;
}
