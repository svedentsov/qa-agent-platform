package com.svedentsov.rag.issues.domain.entity;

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
 * Версия задачи для отслеживания истории изменений.
 */
@Table("issue_versions")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class IssueVersion {

    @Id
    private UUID id;

    @Column("issue_id")
    private UUID issueId;

    @Column("version")
    private Integer version;

    @Column("field_name")
    private String fieldName;  // Какое поле изменилось

    @Column("old_value")
    private String oldValue;  // Старое значение

    @Column("new_value")
    private String newValue;  // Новое значение

    @Column("change_type")
    private ChangeType changeType;

    @Column("changed_by")
    private UUID changedBy;

    @CreatedDate
    @Column("changed_at")
    private OffsetDateTime changedAt;

    @Column("comment")
    private String comment;  // Комментарий к изменению

    @Column("snapshot")
    private Json snapshot;  // Полный снимок задачи на момент изменения (JSON)

    /**
     * Тип изменения.
     */
    public enum ChangeType {
        /**
         * Создание задачи.
         */
        CREATED,

        /**
         * Обновление поля.
         */
        UPDATED,

        /**
         * Изменение статуса.
         */
        STATUS_CHANGED,

        /**
         * Изменение приоритета.
         */
        PRIORITY_CHANGED,

        /**
         * Назначение исполнителя.
         */
        ASSIGNED,

        /**
         * Снятие исполнителя.
         */
        UNASSIGNED,

        /**
         * Добавление связи.
         */
        LINK_ADDED,

        /**
         * Удаление связи.
         */
        LINK_REMOVED,

        /**
         * Добавление комментария.
         */
        COMMENT_ADDED,

        /**
         * Закрытие задачи.
         */
        CLOSED,

        /**
         * Переоткрытие задачи.
         */
        REOPENED,

        /**
         * Переход в workflow.
         */
        WORKFLOW_TRANSITION
    }
}
