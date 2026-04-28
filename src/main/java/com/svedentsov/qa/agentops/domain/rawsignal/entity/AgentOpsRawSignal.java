package com.svedentsov.qa.agentops.domain.rawsignal.entity;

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

@Table("agentops_raw_signals")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsRawSignal {

    @Id
    private UUID id;

    @Column("code")
    private String code;

    @Column("display_name")
    private String displayName;

    @Column("category")
    private String category;

    @Column("signal_type")
    private String signalType;

    @Column("status")
    private String status;

    @Column("source_id")
    private UUID sourceId;

    @Column("data_type")
    private String dataType;

    @Column("unit")
    private String unit;

    @Column("frequency")
    private String frequency;

    @Column("is_required")
    private boolean required;

    @Column("description")
    private String description;

    @Column("owner")
    private String owner;

    @Column("domains")
    private Json domains;

    @Column("derived_signal_codes")
    private Json derivedSignalCodes;

    @Column("source_signal_codes")
    private Json sourceSignalCodes;

    @Column("sample_values")
    private Json sampleValues;

    @Column("formula")
    private String formula;

    @Column("formula_config")
    private Json formulaConfig;

    @Column("quality_thresholds")
    private Json qualityThresholds;

    @Column("quality_status")
    private String qualityStatus;

    @Column("missing_rate")
    private BigDecimal missingRate;

    @Column("freshness_seconds")
    private Long freshnessSeconds;

    @Column("volume_7d")
    private Long volume7d;

    @Column("volume_24h")
    private Long volume24h;

    @Column("volume_7d_avg")
    private Long volume7dAvg;

    @Column("volume_delta_percent")
    private BigDecimal volumeDeltaPercent;

    @Column("duplicate_rate")
    private BigDecimal duplicateRate;

    @Column("last_seen_at")
    private OffsetDateTime lastSeenAt;

    @Column("created_at")
    private OffsetDateTime createdAt;

    @Column("updated_at")
    private OffsetDateTime updatedAt;

    @Column("changed_by")
    private String changedBy;
}
