package com.example.ragollama.tms.domain.testcase.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Сущность для хранения истории объединений тест-кейсов.
 * Позволяет отслеживать какие тест-кейсы были объединены и при необходимости откатить операцию.
 */
@Table("test_case_merge_records")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TestCaseMergeRecord {

    @Id
    private UUID id;

    @Column("project_id")
    private UUID projectId;

    @Column("merged_test_case_id")
    private UUID mergedTestCaseId;

    @Column("source_test_case_ids")
    private List<UUID> sourceTestCaseIds;

    @Column("source_test_case_titles")
    private List<String> sourceTestCaseTitles;

    @Column("merge_reason")
    private String mergeReason;

    @Column("merged_by")
    private String mergedBy;

    @Column("merged_at")
    private OffsetDateTime mergedAt;

    @Column("can_rollback")
    @Builder.Default
    private Boolean canRollback = true;

    @Column("rolled_back_at")
    private OffsetDateTime rolledBackAt;

    @Column("rolled_back_by")
    private String rolledBackBy;

    /**
     * Проверяет, была ли операция отменена.
     */
    public boolean isRolledBack() {
        return rolledBackAt != null;
    }

    /**
     * Проверяет, можно ли откатить операцию.
     */
    public boolean isRollbackAvailable() {
        return Boolean.TRUE.equals(canRollback) && !isRolledBack();
    }
}