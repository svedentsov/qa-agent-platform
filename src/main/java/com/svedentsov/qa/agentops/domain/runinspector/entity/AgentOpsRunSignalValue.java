package com.svedentsov.qa.agentops.domain.runinspector.entity;

import io.r2dbc.postgresql.codec.Json;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Transient;
import org.springframework.data.domain.Persistable;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

@Table("agentops_run_signal_values")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsRunSignalValue implements Persistable<UUID> {

    @Id
    private UUID id;

    @Column("run_id")
    private UUID runId;

    @Column("scorecard_id")
    private UUID scorecardId;

    @Column("signal_code")
    private String signalCode;

    @Column("signal_type")
    private String signalType;

    @Column("value")
    private Json value;

    @Column("numeric_value")
    private BigDecimal numericValue;

    @Column("unit")
    private String unit;

    @Column("source")
    private String source;

    @Column("quality_status")
    private String qualityStatus;

    @Column("used_metric_codes")
    private Json usedMetricCodes;

    @Column("formula")
    private String formula;

    @Column("provenance")
    private Json provenance;

    @Column("observed_at")
    private OffsetDateTime observedAt;

    @Column("created_at")
    private OffsetDateTime createdAt;

    @Transient
    @Builder.Default
    private boolean newEntity = false;

    @Override
    public boolean isNew() {
        return newEntity;
    }
}
