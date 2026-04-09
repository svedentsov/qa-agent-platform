package com.svedentsov.rag.issues.domain.workflow.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.util.UUID;

/**
 * Переход между состояниями workflow.
 * Определяет возможные переходы и условия для них.
 */
@Table("workflow_transitions")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WorkflowTransition {

    @Id
    private UUID id;

    @Column("workflow_id")
    private UUID workflowId;

    @Column("name")
    private String name;

    @Column("description")
    private String description;

    @Column("from_state_id")
    private UUID fromStateId;

    @Column("to_state_id")
    private UUID toStateId;

    @Column("action")
    private String action;  // Действие (submit, approve, reject, close и т.д.)

    @Builder.Default
    @Column("requires_comment")
    private Boolean requiresComment = false;  // Требуется комментарий

    @Builder.Default
    @Column("requires_assignee")
    private Boolean requiresAssignee = false;  // Требуется назначение

    @Column("allowed_roles")
    private String allowedRoles;  // Разрешённые роли (JSON массив)

    @Column("conditions")
    private String conditions;  // Условия перехода (JSON)

    @Column("auto_actions")
    private String autoActions;  // Автоматические действия при переходе (JSON)

    @Column("order_index")
    private Integer orderIndex;  // Порядок отображения

    // ==================== Domain Methods ====================

    /**
     * Проверяет, требуется ли комментарий для перехода.
     */
    public boolean isCommentRequired() {
        return Boolean.TRUE.equals(requiresComment);
    }

    /**
     * Проверяет, требуется ли назначение исполнителя.
     */
    public boolean isAssigneeRequired() {
        return Boolean.TRUE.equals(requiresAssignee);
    }

    /**
     * Проверяет, есть ли ограничения по ролям.
     */
    public boolean hasRoleRestrictions() {
        return allowedRoles != null && !allowedRoles.isBlank();
    }

    /**
     * Проверяет, есть ли автоматические действия.
     */
    public boolean hasAutoActions() {
        return autoActions != null && !autoActions.isBlank();
    }

    /**
     * Проверяет, является ли переход автоматическим.
     */
    public boolean isAuto() {
        return hasAutoActions();
    }

    /**
     * Получает имя исходного статуса (для совместимости с IssueWorkflowService).
     */
    public String getFromStatus() {
        return fromStateId != null ? fromStateId.toString() : null;
    }

    /**
     * Получает имя целевого статуса (для совместимости с IssueWorkflowService).
     */
    public String getToStatus() {
        return toStateId != null ? toStateId.toString() : null;
    }

    /**
     * Проверяет, является ли переход допустимым от одного статуса к другому.
     */
    public boolean isValidTransition(String fromStatus, String toStatus) {
        String currentFrom = getFromStatus();
        String currentTo = getToStatus();

        if (currentFrom != null && !currentFrom.equals(fromStatus)) {
            return false;
        }
        if (currentTo != null && !currentTo.equals(toStatus)) {
            return false;
        }
        return true;
    }
}
