package com.svedentsov.qa.agentops.domain.scenariobuilder.entity;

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

@Table("agentops_scenario_drafts")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsScenarioDraft {

    @Id
    private UUID id;

    @Column("project_id")
    private UUID projectId;

    @Column("package_code")
    private String packageCode;

    @Column("name")
    private String name;

    @Column("goal")
    private String goal;

    @Column("agent_id")
    private String agentId;

    @Column("agent_level")
    private String agentLevel;

    @Column("prompt_version_id")
    private String promptVersionId;

    @Column("model_id")
    private String modelId;

    @Column("dataset_id")
    private UUID datasetId;

    @Column("knowledge_source_id")
    private UUID knowledgeSourceId;

    @Column("check_type")
    private String checkType;

    @Column("quality_threshold")
    private BigDecimal qualityThreshold;

    @Column("expected_json_schema_artifact_id")
    private UUID expectedJsonSchemaArtifactId;

    @Column("expected_json_schema_name")
    private String expectedJsonSchemaName;

    @Column("success_criteria")
    private String successCriteria;

    @Column("require_human_approval")
    private boolean requireHumanApproval;

    @Column("save_artifacts")
    private boolean saveArtifacts;

    @Column("compare_with_baseline")
    private boolean compareWithBaseline;

    @Column("baseline_id")
    private UUID baselineId;

    @Column("test_data_config")
    private Json testDataConfig;

    @Column("edge_cases_config")
    private Json edgeCasesConfig;

    @Column("negative_scenarios_config")
    private Json negativeScenariosConfig;

    @Column("load_run_config")
    private Json loadRunConfig;

    @Column("trace_check_config")
    private Json traceCheckConfig;

    @Column("pipeline_config")
    private Json pipelineConfig;

    @Column("status")
    private String status;

    @Column("created_by")
    private String createdBy;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
