package com.svedentsov.qa.agentops.domain.metriccatalog.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;
import io.r2dbc.postgresql.codec.Json;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

@Table("agentops_metric_definitions")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsMetricDefinition {

    @Id
    private UUID id;

    @Column("code")
    private String code;

    @Column("name")
    private String name;

    @Column("short_name")
    private String shortName;

    @Column("description")
    private String description;

    @Column("what_measures")
    private String whatMeasures;

    @Column("group_id")
    private UUID groupId;

    @Column("unit")
    private String unit;

    @Column("value_type")
    private String valueType;

    @Column("direction")
    private String direction;

    @Column("default_aggregation")
    private String defaultAggregation;

    @Column("source_type")
    private String sourceType;

    @Column("signal_source")
    private String signalSource;

    @Column("formula")
    private String formula;

    @Column("formula_config")
    private Json formulaConfig;

    @Column("normalization")
    private String normalization;

    @Column("pass_threshold")
    private BigDecimal passThreshold;

    @Column("warn_threshold")
    private BigDecimal warnThreshold;

    @Column("fail_threshold")
    private BigDecimal failThreshold;

    @Builder.Default
    @Column("default_hard_gate")
    private boolean defaultHardGate = false;

    @Builder.Default
    @Column("status")
    private String status = "active";

    @Column("owner")
    private String owner;

    @Column("tags")
    private Json tags;

    @Column("domains")
    private Json domains;

    @Column("profiles")
    private Json profiles;

    @Column("examples")
    private Json examples;

    @Column("source_confidence")
    private BigDecimal sourceConfidence;

    @Column("last_measured_at")
    private OffsetDateTime lastMeasuredAt;

    @Column("changed_by")
    private String changedBy;

    @Builder.Default
    @Column("is_active")
    private boolean active = true;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
