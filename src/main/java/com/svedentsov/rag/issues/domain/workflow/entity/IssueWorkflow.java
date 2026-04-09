package com.svedentsov.rag.issues.domain.workflow.entity;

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
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * Workflow для задач.
 * Определяет настраиваемый процесс работы с задачами.
 */
@Table("issue_workflows")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class IssueWorkflow {

    @Id
    private UUID id;

    @Column("project_id")
    private UUID projectId;  // null = глобальный workflow

    @Column("name")
    private String name;

    @Column("description")
    private String description;

    @Column("issue_type")
    private String issueType;  // Для какого типа задач (BUG, Issue, FEATURE и т.д.)

    @Builder.Default
    @Column("is_active")
    private Boolean isActive = true;

    @Builder.Default
    @Column("is_default")
    private Boolean isDefault = false;

    @Column("created_by")
    private UUID createdBy;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;

    // ==================== Domain Methods ====================

    /**
     * Активирует workflow.
     */
    public void activate() {
        this.isActive = true;
        this.updatedAt = OffsetDateTime.now();
    }

    /**
     * Деактивирует workflow.
     */
    public void deactivate() {
        this.isActive = false;
        this.updatedAt = OffsetDateTime.now();
    }

    /**
     * Устанавливает как workflow по умолчанию.
     */
    public void setAsDefault() {
        this.isDefault = true;
        this.updatedAt = OffsetDateTime.now();
    }

    /**
     * Проверяет, является ли workflow глобальным.
     */
    public boolean isGlobal() {
        return projectId == null;
    }

    /**
     * Получает список переходов для workflow.
     * Примечание: полная реализация требует отдельной таблицы связей.
     */
    public List<WorkflowTransition> getTransitions() {
        // Заглушка - полная реализация требует отдельной таблицы workflow_transitions
        return Collections.emptyList();
    }

    /**
     * Получает состояние workflow по имени.
     * Примечание: полная реализация требует отдельной таблицы состояний.
     */
    public WorkflowState getState(String statusName) {
        // Заглушка - полная реализация требует отдельной таблицы состояний
        return null;
    }
}
