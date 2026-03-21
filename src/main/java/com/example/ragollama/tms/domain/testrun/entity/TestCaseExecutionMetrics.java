package com.example.ragollama.tms.domain.testrun.entity;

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
 * Метрики выполнения тест-кейсов.
 */
@Table("test_case_execution_metrics")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TestCaseExecutionMetrics {

    @Id
    private UUID id;

    @Column("test_case_id")
    private UUID testCaseId;

    @Builder.Default
    @Column("total_executions")
    private int totalExecutions = 0;

    @Builder.Default
    @Column("passed_count")
    private int passedCount = 0;

    @Builder.Default
    @Column("failed_count")
    private int failedCount = 0;

    @Builder.Default
    @Column("blocked_count")
    private int blockedCount = 0;

    @Builder.Default
    @Column("skipped_count")
    private int skippedCount = 0;

    @Column("avg_duration_seconds")
    private Double avgDurationSeconds;

    @Column("min_duration_seconds")
    private Double minDurationSeconds;

    @Column("max_duration_seconds")
    private Double maxDurationSeconds;

    @Column("last_execution_at")
    private OffsetDateTime lastExecutionAt;

    @Column("last_result")
    private String lastResult;

    @Builder.Default
    @Column("flaky_score")
    private Double flakyScore = 0.0;

    @Column("stability_trend")
    private StabilityTrend stabilityTrend;

    @CreatedDate
    @Column("calculated_at")
    private OffsetDateTime calculatedAt;

    public enum StabilityTrend {
        IMPROVING,
        DECLINING,
        STABLE
    }

    /**
     * Вычислить процент прохождения.
     */
    public Double getPassRate() {
        if (totalExecutions == 0) return null;
        return (passedCount * 100.0) / totalExecutions;
    }
}