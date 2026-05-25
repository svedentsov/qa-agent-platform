package com.svedentsov.qa.agentops.domain.scenariogenerator.entity;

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

@Table("agentops_scenario_generation_runs")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsScenarioGenerationRun {

    @Id
    private UUID id;

    @Column("project_id")
    private UUID projectId;

    @Column("agent_id")
    private String agentId;

    @Column("agent_name")
    private String agentName;

    @Column("agent_level")
    private String agentLevel;

    @Column("goal")
    private String goal;

    @Column("domain_code")
    private String domainCode;

    @Column("domain_name")
    private String domainName;

    @Column("knowledge_source_ids")
    private Json knowledgeSourceIds;

    @Column("check_types")
    private Json checkTypes;

    @Column("generation_level")
    private String generationLevel;

    @Column("scenario_count_requested")
    private int scenarioCountRequested;

    @Column("scenario_count_generated")
    private int scenarioCountGenerated;

    @Column("creativity")
    private BigDecimal creativity;

    @Column("language")
    private String language;

    @Column("preset_id")
    private UUID presetId;

    @Column("status")
    private String status;

    @Column("progress_percent")
    private int progressPercent;

    @Column("error_message")
    private String errorMessage;

    @Column("created_by")
    private String createdBy;

    @Column("started_at")
    private OffsetDateTime startedAt;

    @Column("completed_at")
    private OffsetDateTime completedAt;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
