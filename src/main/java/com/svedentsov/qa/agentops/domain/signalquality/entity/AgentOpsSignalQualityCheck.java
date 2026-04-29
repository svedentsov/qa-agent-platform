package com.svedentsov.qa.agentops.domain.signalquality.entity;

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

import java.time.OffsetDateTime;
import java.util.UUID;

@Table("agentops_signal_quality_checks")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsSignalQualityCheck implements Persistable<UUID> {

    @Id
    private UUID id;

    @Column("run_id")
    private UUID runId;

    @Column("scorecard_id")
    private UUID scorecardId;

    @Column("profile_code")
    private String profileCode;

    @Column("status")
    private String status;

    @Column("metric_calculation_status")
    private String metricCalculationStatus;

    @Column("severity_counts")
    private Json severityCounts;

    @Column("context")
    private Json context;

    @Column("started_at")
    private OffsetDateTime startedAt;

    @Column("completed_at")
    private OffsetDateTime completedAt;

    @Column("created_by")
    private String createdBy;

    @Transient
    @Builder.Default
    private boolean newEntity = false;

    @Override
    public boolean isNew() {
        return newEntity;
    }
}
