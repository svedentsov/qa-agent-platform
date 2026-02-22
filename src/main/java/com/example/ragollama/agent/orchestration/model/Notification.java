package com.example.ragollama.agent.orchestration.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Сущность уведомления пользователя.
 * Используется для информирования о событиях в системе.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("notifications")
public class Notification {
    
    /**
     * Уникальный идентификатор уведомления.
     */
    @Id
    private UUID id;
    
    /**
     * ID пользователя-получателя.
     */
    @Column("user_id")
    private String userId;
    
    /**
     * Тип уведомления.
     */
    private NotificationType type;
    
    /**
     * Заголовок уведомления.
     */
    private String title;
    
    /**
     * Текст уведомления.
     */
    private String message;
    
    /**
     * Уровень важности.
     */
    private Severity severity;
    
    /**
     * Тип связанной сущности.
     */
    @Column("related_entity_type")
    private String relatedEntityType;
    
    /**
     * ID связанной сущности.
     */
    @Column("related_entity_id")
    private UUID relatedEntityId;
    
    /**
     * Прочитано ли уведомление.
     */
    @Column("is_read")
    @Builder.Default
    private boolean isRead = false;
    
    /**
     * Время прочтения.
     */
    @Column("read_at")
    private Instant readAt;
    
    /**
     * Время создания.
     */
    @CreatedDate
    @Column("created_at")
    private Instant createdAt;
    
    /**
     * Время истечения (после которого уведомление можно удалить).
     */
    @Column("expires_at")
    private Instant expiresAt;
    
    /**
     * Тип уведомления.
     */
    public enum NotificationType {
        PIPELINE_COMPLETED,
        PIPELINE_FAILED,
        APPROVAL_REQUIRED,
        APPROVAL_APPROVED,
        APPROVAL_REJECTED,
        AGENT_FAILURE,
        TEST_CASE_GENERATED,
        TEST_CASE_REVIEWED,
        DUPLICATE_FOUND,
        SYSTEM_NOTIFICATION
    }
    
    /**
     * Уровень важности уведомления.
     */
    public enum Severity {
        INFO,
        WARNING,
        ERROR,
        SUCCESS
    }
    
    /**
     * Типы связанных сущностей.
     */
    public static final String ENTITY_TEST_CASE = "TEST_CASE";
    public static final String ENTITY_PIPELINE = "PIPELINE";
    public static final String ENTITY_APPROVAL = "APPROVAL";
    public static final String ENTITY_PROJECT = "PROJECT";
    public static final String ENTITY_DRAFT = "DRAFT";
}