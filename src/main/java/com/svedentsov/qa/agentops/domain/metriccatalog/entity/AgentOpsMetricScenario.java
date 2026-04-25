package com.svedentsov.qa.agentops.domain.metriccatalog.entity;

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

@Table("agentops_metric_scenarios")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsMetricScenario {

    @Id
    private UUID id;

    @Column("metric_id")
    private UUID metricId;

    @Column("code")
    private String code;

    @Column("name")
    private String name;

    @Column("description")
    private String description;

    @Column("input_example")
    private Json inputExample;

    @Column("expected_output")
    private Json expectedOutput;

    @Column("sample_score")
    private BigDecimal sampleScore;

    @Column("sort_order")
    private int sortOrder;

    @Column("created_at")
    private OffsetDateTime createdAt;

    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
