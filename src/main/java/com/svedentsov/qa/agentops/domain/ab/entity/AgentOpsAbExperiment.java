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

@Table("agentops_ab_experiments")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsAbExperiment {

    @Id
    private UUID id;

    @Column("project_id")
    private UUID projectId;

    @Column("code")
    private String code;

    @Column("name")
    private String name;

    @Column("description")
    private String description;

    @Column("experiment_type")
    private String experimentType;

    @Column("scenario_name")
    private String scenarioName;

    @Column("status")
    private String status;

    @Column("environment")
    private String environment;

    @Column("package_code")
    private String packageCode;

    @Column("agent_name")
    private String agentName;

    @Column("agent_level")
    private String agentLevel;

    @Column("language")
    private String language;

    @Column("model_name")
    private String modelName;

    @Column("temperature")
    private BigDecimal temperature;

    @Column("period_start")
    private OffsetDateTime periodStart;

    @Column("period_end")
    private OffsetDateTime periodEnd;

    @Column("owner_name")
    private String ownerName;

    @Column("current_run_id")
    private UUID currentRunId;

    @Column("winning_variant_id")
    private UUID winningVariantId;

    @Column("confidence")
    private BigDecimal confidence;

    @Column("summary")
    private Json summary;

    @Column("problem_cases")
    private Json problemCases;

    @Column("recommendations")
    private Json recommendations;

    @Column("created_by")
    private String createdBy;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
