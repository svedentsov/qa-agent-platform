package com.example.ragollama.testcases.domain.entity;

import io.r2dbc.postgresql.codec.Json;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
// import org.springframework.data.annotation.Version; // Отключен - см. комментарий ниже
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Table("test_case_workflows")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TestCaseWorkflow {

    @Id
    private UUID id;

    @Column("test_case_id")
    private UUID testCaseId;

    @Column("draft_id")
    private UUID draftId;

    @Column("pipeline_execution_id")
    private UUID pipelineExecutionId;

    @Column("workflow_type")
    private WorkflowType workflowType;

    @Column("current_stage")
    private String currentStage;

    @Builder.Default
    @Column("stage_status")
    private StageStatus stageStatus = StageStatus.IN_PROGRESS;

    @Column("context_data")
    private Json contextDataJson;

    @Column("assigned_to")
    private String assignedTo;

    @Builder.Default
    @Column("started_at")
    private OffsetDateTime startedAt = OffsetDateTime.now();

    @Column("paused_at")
    private OffsetDateTime pausedAt;

    @Column("completed_at")
    private OffsetDateTime completedAt;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;

    // Optimistic locking отключен - может вызывать ConcurrentModificationException
    // при retry-логике в TestCaseWorkflowService
    // @Version
    // @Builder.Default
    // private Long version = 0L;

    public enum WorkflowType {
        CHECKLIST_GENERATION,
        DETAILING,
        FINAL_REVIEW
    }

    public enum StageStatus {
        IN_PROGRESS,
        PAUSED_WAITING_HUMAN,
        COMPLETED,
        FAILED
    }
}
