package com.example.ragollama.tms.domain.testplan.entity;

import com.example.ragollama.tms.domain.testcase.model.Priority;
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
 * Элемент плана тестирования - связь между планом и тест-кейсом.
 * Аналог test case в iteration в Zephyr Scale.
 */
@Table("test_plan_items")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TestPlanItem {

    @Id
    private UUID id;

    @Column("plan_id")
    private UUID planId;

    @Column("test_case_id")
    private UUID testCaseId;

    @Builder.Default
    @Column("sort_order")
    private Integer sortOrder = 0;

    @Builder.Default
    @Column("is_enabled")
    private Boolean isEnabled = true;

    @Column("custom_priority")
    private Priority customPriority;

    @Column("custom_test_data")
    private Json customTestData;

    @Column("notes")
    private String notes;

    @Column("added_by")
    private String addedBy;

    @CreatedDate
    @Column("added_at")
    private OffsetDateTime addedAt;
}