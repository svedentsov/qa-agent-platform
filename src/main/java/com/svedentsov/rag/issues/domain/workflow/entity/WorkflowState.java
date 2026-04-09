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
 * Состояние workflow.
 * Определяет возможные статусы в рамках workflow.
 */
@Table("workflow_states")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WorkflowState {

    @Id
    private UUID id;

    @Column("workflow_id")
    private UUID workflowId;

    @Column("name")
    private String name;

    @Column("description")
    private String description;

    @Column("status")
    private String status;  // Соответствующий IssueStatus

    @Builder.Default
    @Column("is_initial")
    private Boolean isInitial = false;  // Начальное состояние

    @Builder.Default
    @Column("is_final")
    private Boolean isFinal = false;  // Конечное состояние

    @Builder.Default
    @Column("is_resolved")
    private Boolean isResolved = false;  // Состояние означает "решено"

    @Column("color")
    private String color;  // Цвет для UI

    @Column("icon")
    private String icon;  // Иконка для UI

    @Column("order_index")
    private Integer orderIndex;  // Порядок отображения

    // ==================== Domain Methods ====================

    /**
     * Проверяет, является ли состояние начальным.
     */
    public boolean isInitialState() {
        return Boolean.TRUE.equals(isInitial);
    }

    /**
     * Проверяет, является ли состояние конечным.
     */
    public boolean isFinalState() {
        return Boolean.TRUE.equals(isFinal);
    }

    /**
     * Проверяет, означает ли состояние "решено".
     */
    public boolean isResolvedState() {
        return Boolean.TRUE.equals(isResolved);
    }
}
