package com.example.ragollama.tms.domain.integration.entity;

import io.r2dbc.postgresql.codec.Json;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Операции массового редактирования тест-кейсов.
 */
@Table("test_case_bulk_operations")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TestCaseBulkOperation {

    @Id
    private UUID id;

    @Column("project_id")
    private UUID projectId;

    @Column("user_id")
    private String userId;

    @Column("operation_type")
    private OperationType operationType;

    @Column("target_ids")
    private UUID[] targetIds;

    @Column("operation_config")
    private Json operationConfig;

    @Column("total_count")
    private int totalCount;

    @Builder.Default
    @Column("processed_count")
    private int processedCount = 0;

    @Builder.Default
    @Column("success_count")
    private int successCount = 0;

    @Builder.Default
    @Column("error_count")
    private int errorCount = 0;

    @Column("error_details")
    private Json errorDetails;

    @Builder.Default
    @Column("status")
    private Status status = Status.PENDING;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @Column("started_at")
    private OffsetDateTime startedAt;

    @Column("completed_at")
    private OffsetDateTime completedAt;

    public enum OperationType {
        STATUS_CHANGE,
        PRIORITY_CHANGE,
        TYPE_CHANGE,
        TAG_ADD,
        TAG_REMOVE,
        LABEL_ADD,
        LABEL_REMOVE,
        OWNER_CHANGE,
        REVIEWER_CHANGE,
        MOVE_TO_PROJECT,
        AUTOMATION_STATUS_CHANGE,
        COMPLEXITY_CHANGE,
        DELETE,
        ARCHIVE,
        RESTORE,
        CLONE
    }

    public enum Status {
        PENDING,
        PROCESSING,
        COMPLETED,
        FAILED,
        CANCELLED
    }
}