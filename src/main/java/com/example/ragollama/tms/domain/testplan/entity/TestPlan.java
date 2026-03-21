package com.example.ragollama.tms.domain.testplan.entity;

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
 * План тестирования - основная сущность для организации тестирования.
 * Аналог Test Cycle в Zephyr Scale.
 * <p>
 * TestPlan содержит набор тест-кейсов (TestPlanItem) и может иметь несколько прогонов (TestRun).
 * Это главная сущность для планирования и отслеживания тестирования.
 */
@Table("test_plans")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TestPlan {

    @Id
    private UUID id;

    @Column("project_id")
    private UUID projectId;

    @Column("parent_plan_id")
    private UUID parentPlanId;

    @Column("name")
    private String name;

    @Column("description")
    private String description;

    @Builder.Default
    @Column("type")
    private PlanType type = PlanType.FUNCTIONAL;

    @Builder.Default
    @Column("status")
    private PlanStatus status = PlanStatus.DRAFT;

    @Builder.Default
    @Column("priority")
    private Integer priority = 0;

    @Column("estimated_duration_minutes")
    private Integer estimatedDurationMinutes;

    @Builder.Default
    @Column("test_case_count")
    private Integer testCaseCount = 0;

    @Column("last_run_at")
    private OffsetDateTime lastRunAt;

    @Column("last_run_status")
    private String lastRunStatus;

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

    /**
     * Тип плана тестирования.
     */
    public enum PlanType {
        FUNCTIONAL, REGRESSION, SMOKE, INTEGRATION, E2E, PERFORMANCE, SECURITY, ACCEPTANCE, EXPLORATORY, ADHOC
    }

    /**
     * Статус плана тестирования.
     */
    public enum PlanStatus {
        DRAFT,        // Черновик - план создается
        ACTIVE,       // Активный - план в работе
        IN_PROGRESS,  // В процессе выполнения
        COMPLETED,    // Завершен
        ARCHIVED      // Архивный
    }
}
