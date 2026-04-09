package com.svedentsov.rag.issues.domain.entity;

import com.svedentsov.rag.issues.domain.model.AssigneeType;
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
 * История назначений задачи.
 * Фиксирует каждое назначение задачи пользователю или агенту.
 */
@Table("issue_assignments")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class IssueAssignment {

    @Id
    private UUID id;

    @Column("issue_id")
    private UUID issueId;

    @Column("assignee_type")
    private AssigneeType assigneeType;

    @Column("assignee_id")
    private UUID assigneeId;  // ID пользователя или агента

    @Column("agent_type")
    private String agentType;  // Тип агента (если assigneeType = AGENT)

    @Column("assigned_by")
    private UUID assignedBy;  // Кто назначил

    @CreatedDate
    @Column("assigned_at")
    private OffsetDateTime assignedAt;

    @Column("accepted_at")
    private OffsetDateTime acceptedAt;  // Когда исполнитель принял задачу

    @Column("completed_at")
    private OffsetDateTime completedAt;  // Когда исполнитель завершил работу

    @Column("status")
    @Builder.Default
    private AssignmentStatus status = AssignmentStatus.PENDING;

    @Column("result")
    private String result;  // Результат выполнения (для агентов)

    @Column("result_details")
    private String resultDetails;  // Детали результата в JSON

    /**
     * Статус назначения.
     */
    public enum AssignmentStatus {
        /**
         * Ожидает принятия.
         */
        PENDING,

        /**
         * Принято, в работе.
         */
        IN_PROGRESS,

        /**
         * Выполнено успешно.
         */
        COMPLETED,

        /**
         * Выполнено с ошибкой.
         */
        FAILED,

        /**
         * Отменено.
         */
        CANCELLED,

        /**
         * Отклонено исполнителем.
         */
        DECLINED
    }

    // ==================== Domain Methods ====================

    /**
     * Принимает назначение.
     */
    public void accept() {
        this.status = AssignmentStatus.IN_PROGRESS;
        this.acceptedAt = OffsetDateTime.now();
    }

    /**
     * Завершает назначение успешно.
     */
    public void complete(String result) {
        this.status = AssignmentStatus.COMPLETED;
        this.result = result;
        this.completedAt = OffsetDateTime.now();
    }

    /**
     * Завершает назначение с ошибкой.
     */
    public void fail(String errorDetails) {
        this.status = AssignmentStatus.FAILED;
        this.resultDetails = errorDetails;
        this.completedAt = OffsetDateTime.now();
    }

    /**
     * Отменяет назначение.
     */
    public void cancel() {
        this.status = AssignmentStatus.CANCELLED;
        this.completedAt = OffsetDateTime.now();
    }

    /**
     * Отклоняет назначение.
     */
    public void decline(String reason) {
        this.status = AssignmentStatus.DECLINED;
        this.resultDetails = reason;
        this.completedAt = OffsetDateTime.now();
    }

    /**
     * Проверяет, является ли назначение активным.
     */
    public boolean isActive() {
        return status == AssignmentStatus.PENDING || status == AssignmentStatus.IN_PROGRESS;
    }

    /**
     * Проверяет, является ли назначение для агента.
     */
    public boolean isAgentAssignment() {
        return assigneeType == AssigneeType.AGENT;
    }
}
