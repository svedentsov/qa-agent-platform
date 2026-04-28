package com.svedentsov.qa.agentops.domain.metricrelations.entity;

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

@Table("agentops_metric_relations")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsMetricRelation {

    @Id
    private UUID id;

    @Column("source_metric_id")
    private UUID sourceMetricId;

    @Column("target_metric_id")
    private UUID targetMetricId;

    @Column("relation_type")
    private String relationType;

    @Column("influence_type")
    private String influenceType;

    @Column("strength")
    private BigDecimal strength;

    @Column("confidence")
    private BigDecimal confidence;

    @Column("critical")
    private boolean critical;

    @Column("conflict_risk")
    private String conflictRisk;

    @Column("shared_signals")
    private Json sharedSignals;

    @Column("aggregation_impact")
    private String aggregationImpact;

    @Column("explanation")
    private String explanation;

    @Column("why_it_matters")
    private Json whyItMatters;

    @Column("recommendations")
    private Json recommendations;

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
