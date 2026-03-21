package com.example.ragollama.tms.domain.testrun.entity;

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

/**
 * Результат выполнения тест-кейса в прогоне.
 */
@Table("test_run_results")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TestRunResult {

    @Id
    private UUID id;

    @Column("test_run_id")
    private UUID testRunId;

    @Column("test_case_id")
    private UUID testCaseId;

    @Column("suite_item_id")
    private UUID suiteItemId;

    @Builder.Default
    @Column("status")
    private ResultStatus status = ResultStatus.NOT_RUN;

    @Column("actual_result")
    private String actualResult;

    @Column("comments")
    private String comments;

    @Column("defects")
    private String[] defects;

    @Column("started_at")
    private OffsetDateTime startedAt;

    @Column("completed_at")
    private OffsetDateTime completedAt;

    @Column("duration_seconds")
    private Integer durationSeconds;

    @Column("steps_results")
    private Json stepsResults;

    @Column("attachments")
    private String[] attachments;

    @Column("test_data_used")
    private Json testDataUsed;

    @Column("executed_by")
    private String executedBy;

    @Column("executed_at")
    private OffsetDateTime executedAt;

    @Column("automated_log")
    private String automatedLog;

    @Column("stack_trace")
    private String stackTrace;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;

    /**
     * Статус результата выполнения.
     */
    public enum ResultStatus {
        PASSED, FAILED, BLOCKED, SKIPPED, NOT_RUN
    }

    /**
     * Проверить, выполнен ли тест.
     */
    public boolean isExecuted() {
        return status != ResultStatus.NOT_RUN;
    }

    /**
     * Вычислить длительность в минутах.
     */
    public long getDurationMinutes() {
        if (durationSeconds == null) return 0;
        return durationSeconds / 60;
    }
}