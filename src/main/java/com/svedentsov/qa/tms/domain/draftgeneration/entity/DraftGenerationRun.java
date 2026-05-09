package com.svedentsov.qa.tms.domain.draftgeneration.entity;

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

import java.time.OffsetDateTime;
import java.util.UUID;

@Table("draft_generation_runs")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DraftGenerationRun {

    @Id
    private UUID id;

    @Builder.Default
    @Column("agent_name")
    private String agentName = "test-case-draft-generator";

    @Column("project_id")
    private UUID projectId;

    @Builder.Default
    @Column("status")
    private RunStatus status = RunStatus.QUEUED;

    @Column("verdict")
    private RunVerdict verdict;

    @Builder.Default
    @Column("progress")
    private Integer progress = 0;

    @Column("current_stage")
    private String currentStage;

    @Column("requirement_ids_json")
    private Json requirementIdsJson;

    @Column("settings_json")
    private Json settingsJson;

    @Column("additional_context")
    private String additionalContext;

    @Column("compiled_source")
    private String compiledSource;

    @Column("raw_llm_response")
    private String rawLlmResponse;

    @Column("extracted_json")
    private Json extractedJson;

    @Column("quality_report_json")
    private Json qualityReportJson;

    @Column("metrics_json")
    private Json metricsJson;

    @Column("draft_items_json")
    private Json draftItemsJson;

    @Column("test_case_ids_json")
    private Json testCaseIdsJson;

    @Column("error_message")
    private String errorMessage;

    @Column("started_at")
    private OffsetDateTime startedAt;

    @Column("completed_at")
    private OffsetDateTime completedAt;

    @Column("created_by")
    private String createdBy;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;

    public enum RunStatus {
        QUEUED,
        RUNNING,
        COMPLETED,
        FAILED,
        CANCELLED
    }

    public enum RunVerdict {
        PASS,
        WARNING,
        FAIL
    }
}
