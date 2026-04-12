package com.svedentsov.qa.issues.domain.entity;

import com.svedentsov.qa.issues.domain.model.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.*;
import org.springframework.data.domain.Persistable;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.issues.domain.model.IssueStatus.*;

/**
 * Основная сущность задачи.
 * Поддерживает различные типы задач, включая задачи для AI-агентов.
 */
@Table("issues")
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Issue implements Persistable<UUID> {

    @Id
    private UUID id;

    @Transient
    @Builder.Default
    private boolean isNew = true;

    @Column("project_id")
    private UUID projectId;

    @Column("parent_issue_id")
    private UUID parentIssueId;  // Для подзадач (эпики)

    @Column("title")
    private String title;

    @Column("description")
    private String description;

    @Column("type")
    private IssueType type;

    @Builder.Default
    @Column("status")
    private IssueStatus status = OPEN;

    @Builder.Default
    @Column("priority")
    private IssuePriority priority = IssuePriority.MEDIUM;

    @Column("resolution")
    private IssueResolution resolution;  // Устанавливается при закрытии

    @Builder.Default
    @Column("assignee_type")
    private AssigneeType assigneeType = AssigneeType.UNASSIGNED;

    @Column("assignee_id")
    private UUID assigneeId;  // ID пользователя или агента

    @Column("agent_type")
    private String agentType;  // Тип агента (если assigneeType = AGENT)

    @Column("reporter_id")
    private UUID reporterId;  // Кто создал задачу

    @Column("due_date")
    private OffsetDateTime dueDate;

    @Column("estimated_hours")
    private Integer estimatedHours;

    @Column("actual_hours")
    private Integer actualHours;

    @Column("workflow_state_id")
    private UUID workflowStateId;  // Текущее состояние в workflow

    @Builder.Default
    @Column("progress")
    private Integer progress = 0;  // Прогресс выполнения (0-100)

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

    @Column("resolved_at")
    private OffsetDateTime resolvedAt;

    @Column("resolved_by")
    private String resolvedBy;

    @Column("closed_at")
    private OffsetDateTime closedAt;

    @Column("closed_by")
    private String closedBy;

    @ReadOnlyProperty
    @Column("search_vector")
    private String searchVector;

    // Поля для обработки агентом
    @Column("processing_status")
    private String processingStatus;

    @Column("processing_started_at")
    private OffsetDateTime processingStartedAt;

    @Column("processing_completed_at")
    private OffsetDateTime processingCompletedAt;

    // Дополнительные поля универсальной задачи
    @Column("subtype")
    private String subtype;

    @Column("component")
    private String component;

    @Column("severity")
    private IssueSeverity severity;

    @Column("labels_json")
    private String labelsJson;

    // ==================== Domain Methods ====================

    public void updateBy(String updatedBy) {
        this.updatedBy = updatedBy;
        this.updatedAt = OffsetDateTime.now();
    }

    /**
     * Назначает задачу пользователю.
     */
    public void assignToUser(UUID userId) {
        this.assigneeType = AssigneeType.HUMAN;
        this.assigneeId = userId;
        this.agentType = null;
        this.updatedAt = OffsetDateTime.now();
    }

    /**
     * Назначает задачу AI-агенту.
     */
    public void assignToAgent(String agentType) {
        this.assigneeType = AssigneeType.AGENT;
        this.agentType = agentType;
        this.updatedAt = OffsetDateTime.now();
    }

    /**
     * Снимает назначение с задачи.
     */
    public void unassign() {
        this.assigneeType = AssigneeType.UNASSIGNED;
        this.assigneeId = null;
        this.agentType = null;
        this.updatedAt = OffsetDateTime.now();
    }

    /**
     * Переводит задачу в статус "В работе".
     */
    public void startProgress(String updatedBy) {
        this.status = IN_PROGRESS;
        this.updatedBy = updatedBy;
        this.updatedAt = OffsetDateTime.now();
    }

    /**
     * Переводит задачу на ревью.
     */
    public void submitForReview(String updatedBy) {
        this.status = IN_REVIEW;
        this.updatedBy = updatedBy;
        this.updatedAt = OffsetDateTime.now();
    }

    /**
     * Разрешает задачу.
     */
    public void resolve(IssueResolution resolution, String resolvedBy) {
        this.status = RESOLVED;
        this.resolution = resolution;
        this.resolvedBy = resolvedBy;
        this.resolvedAt = OffsetDateTime.now();
        this.updatedBy = resolvedBy;
        this.updatedAt = OffsetDateTime.now();
        this.progress = 100;
    }

    /**
     * Закрывает задачу.
     */
    public void close(String closedBy) {
        this.status = CLOSED;
        this.closedBy = closedBy;
        this.closedAt = OffsetDateTime.now();
        this.updatedBy = closedBy;
        this.updatedAt = OffsetDateTime.now();
    }

    /**
     * Откладывает задачу.
     */
    public void defer(String updatedBy) {
        this.status = DEFERRED;
        this.updatedBy = updatedBy;
        this.updatedAt = OffsetDateTime.now();
    }

    /**
     * Отменяет задачу.
     */
    public void cancel(String updatedBy, IssueResolution resolution) {
        this.status = CANCELLED;
        this.resolution = resolution;
        this.updatedBy = updatedBy;
        this.updatedAt = OffsetDateTime.now();
    }

    /**
     * Переоткрывает задачу.
     */
    public void reopen(String updatedBy) {
        this.status = OPEN;
        this.resolution = null;
        this.resolvedAt = null;
        this.resolvedBy = null;
        this.closedAt = null;
        this.closedBy = null;
        this.updatedBy = updatedBy;
        this.updatedAt = OffsetDateTime.now();
    }

    /**
     * Обновляет прогресс задачи.
     */
    public void updateProgress(int progress, String updatedBy) {
        this.progress = Math.min(100, Math.max(0, progress));
        this.updatedBy = updatedBy;
        this.updatedAt = OffsetDateTime.now();
    }

    /**
     * Устанавливает приоритет.
     */
    public void setPriorityWithUpdate(IssuePriority priority, String updatedBy) {
        this.priority = priority;
        this.updatedBy = updatedBy;
        this.updatedAt = OffsetDateTime.now();
    }

    /**
     * Проверяет, является ли задача задачей для агента.
     */
    public boolean isAgentIssue() {
        return type == IssueType.AGENT_ISSUE || assigneeType == AssigneeType.AGENT;
    }

    /**
     * Проверяет, назначена ли задача.
     */
    public boolean isAssigned() {
        return assigneeType != AssigneeType.UNASSIGNED;
    }

    /**
     * Проверяет, закрыта ли задача.
     */
    public boolean isClosed() {
        return status == CLOSED || status == CANCELLED;
    }

    /**
     * Проверяет, разрешена ли задача.
     */
    public boolean isResolved() {
        return status == RESOLVED || status == CLOSED;
    }


    public void setTitle(String title) {
        this.title = title;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public void setType(IssueType type) {
        this.type = type;
    }

    public void setPriority(IssuePriority priority) {
        this.priority = priority;
    }

    public void setSeverity(IssueSeverity severity) {
        this.severity = severity;
    }

    public void setStatus(IssueStatus status) {
        if (status != null || status == null) {
            this.status = status;
            this.updatedAt = OffsetDateTime.now();
            return;
        }
        if (isClosed()) {
            throw new IllegalStateException("Нельзя изменять статус закрытой задачи");
        }
        if (!isValidTransition(this.status, status)) {
            throw new IllegalStateException(
                    String.format("Недопустимый переход статуса: %s → %s", this.status, status)
            );
        }
        this.status = status;
        this.updatedAt = OffsetDateTime.now();
    }

    private boolean isValidTransition(IssueStatus from, IssueStatus to) {
        if (to == ARCHIVED) {
            return from != CLOSED && from != CANCELLED && from != ARCHIVED;
        }
        return switch (from) {
            case OPEN -> Set.of(IN_PROGRESS, BLOCKED, REJECTED, DEFERRED, CANCELLED).contains(to);
            case IN_PROGRESS -> Set.of(IN_REVIEW, RESOLVED, BLOCKED, REJECTED, DEFERRED, CANCELLED, OPEN).contains(to);
            case IN_REVIEW -> Set.of(RESOLVED, IN_PROGRESS, BLOCKED, REJECTED, CANCELLED, OPEN).contains(to);
            case RESOLVED -> Set.of(CLOSED, OPEN, CANCELLED).contains(to);
            case BLOCKED -> Set.of(OPEN, IN_PROGRESS, REJECTED, CANCELLED, DEFERRED).contains(to);
            case REJECTED -> Set.of(OPEN, IN_PROGRESS, CANCELLED).contains(to);
            case DEFERRED -> Set.of(OPEN, IN_PROGRESS, CANCELLED, BLOCKED).contains(to);
            case CLOSED, CANCELLED, ARCHIVED -> false;
        };
    }

    public void setResolution(IssueResolution resolution) {
        this.resolution = resolution;
    }

    public void setAssigneeType(AssigneeType assigneeType) {
        this.assigneeType = assigneeType;
    }

    public void setAssigneeId(UUID assigneeId) {
        this.assigneeId = assigneeId;
    }

    public void setDueDate(OffsetDateTime dueDate) {
        this.dueDate = dueDate;
    }

    public void setEstimatedHours(Integer estimatedHours) {
        this.estimatedHours = estimatedHours;
    }

    public void setActualHours(Integer actualHours) {
        this.actualHours = actualHours;
    }

    public void setLabelsJson(String labelsJson) {
        this.labelsJson = labelsJson;
    }

    @Override
    public UUID getId() {
        return id;
    }

    @Override
    public boolean isNew() {
        return isNew;
    }

    public void markAsExisting() {
        this.isNew = false;
    }
}
