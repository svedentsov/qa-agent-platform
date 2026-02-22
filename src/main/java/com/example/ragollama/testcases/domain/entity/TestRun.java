package com.example.ragollama.testcases.domain.entity;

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
 * Тестовый прогон - выполнение тест-кейсов из плана тестирования.
 * Аналог Test Execution в Zephyr Scale.
 */
@Table("test_runs")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TestRun {

    @Id
    private UUID id;

    @Column("project_id")
    private UUID projectId;

    /**
     * Ссылка на план тестирования (основная связь).
     * При создании прогона из плана, тест-кейсы берутся из test_plan_items.
     */
    @Column("plan_id")
    private UUID planId;

    /**
     * @deprecated Используйте planId вместо suiteId.
     * Suite_id сохранен для обратной совместимости.
     */
    @Deprecated
    @Column("suite_id")
    private UUID suiteId;

    @Column("name")
    private String name;

    @Column("description")
    private String description;

    @Builder.Default
    @Column("type")
    private RunType type = RunType.MANUAL;

    @Builder.Default
    @Column("status")
    private RunStatus status = RunStatus.PLANNED;

    // Планирование
    @Column("planned_start_date")
    private OffsetDateTime plannedStartDate;

    @Column("planned_end_date")
    private OffsetDateTime plannedEndDate;

    @Column("actual_start_date")
    private OffsetDateTime actualStartDate;

    @Column("actual_end_date")
    private OffsetDateTime actualEndDate;

    // Метрики
    @Builder.Default
    @Column("total_cases")
    private Integer totalCases = 0;

    @Builder.Default
    @Column("passed_count")
    private Integer passedCount = 0;

    @Builder.Default
    @Column("failed_count")
    private Integer failedCount = 0;

    @Builder.Default
    @Column("blocked_count")
    private Integer blockedCount = 0;

    @Builder.Default
    @Column("skipped_count")
    private Integer skippedCount = 0;

    @Builder.Default
    @Column("not_run_count")
    private Integer notRunCount = 0;

    // Окружение
    @Column("environment")
    private String environment;

    @Column("browser")
    private String browser;

    @Column("os")
    private String os;

    @Column("version")
    private String version;

    @Column("configuration")
    private Json configuration;

    // Связи
    @Column("jira_sprint_id")
    private String jiraSprintId;

    @Column("build_number")
    private String buildNumber;

    @Column("branch")
    private String branch;

    // Аудит
    @Column("created_by")
    private String createdBy;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @Column("updated_by")
    private String updatedBy;

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;

    @Column("completed_by")
    private String completedBy;

    @Column("completed_at")
    private OffsetDateTime completedAt;

    @Column("completion_notes")
    private String completionNotes;

    /**
     * Тип прогона.
     */
    public enum RunType {
        MANUAL, AUTOMATED, MIXED
    }

    /**
     * Статус прогона.
     */
    public enum RunStatus {
        PLANNED, IN_PROGRESS, COMPLETED, CANCELLED, PAUSED
    }

    /**
     * Вычислить процент прохождения.
     */
    public double getPassRate() {
        if (totalCases == null || totalCases == 0) return 0;
        return (passedCount * 100.0) / totalCases;
    }

    /**
     * Вычислить процент выполнения.
     */
    public double getProgressRate() {
        if (totalCases == null || totalCases == 0) return 0;
        int executed = passedCount + failedCount + blockedCount + skippedCount;
        return (executed * 100.0) / totalCases;
    }
}