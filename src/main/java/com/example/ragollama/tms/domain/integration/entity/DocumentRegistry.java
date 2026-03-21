package com.example.ragollama.tms.domain.integration.entity;

import io.r2dbc.postgresql.codec.Json;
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
 * Реестр документов из различных источников.
 * Единый реестр всех документов для отслеживания связей с тест-кейсами.
 */
@Table("document_registry")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DocumentRegistry {

    @Id
    private UUID id;

    // === Идентификация ===

    /**
     * ID во внешней системе (Confluence page ID, Jira key, etc.)
     */
    @Column("external_id")
    private String externalId;

    /**
     * Тип документа
     */
    @Column("document_type")
    private DocumentType documentType;

    // === Содержимое ===

    /**
     * Название документа
     */
    @Column("title")
    private String title;

    /**
     * Краткое содержание или саммари
     */
    @Column("content")
    private String content;

    /**
     * Хеш для отслеживания изменений
     */
    @Column("content_hash")
    private String contentHash;

    // === Источник ===

    /**
     * Система-источник документа
     */
    @Column("source_system")
    private SourceSystem sourceSystem;

    /**
     * URL для перехода к оригиналу
     */
    @Column("source_url")
    private String sourceUrl;

    // === Метаданные ===

    /**
     * Дополнительные метаданные {author, version, labels, etc.}
     */
    @Column("metadata")
    private Json metadata;

    /**
     * Теги для классификации
     */
    @Column("tags")
    private Json tags;

    // === Версионирование ===

    @Column("version")
    @Builder.Default
    private Integer version = 1;

    /**
     * Родительский документ (для версий)
     */
    @Column("parent_id")
    private UUID parentId;

    // === Статус ===

    @Column("status")
    @Builder.Default
    private DocumentStatus status = DocumentStatus.ACTIVE;

    // === Аудит ===

    @Column("created_by")
    private String createdBy;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;

    /**
     * Типы документов в реестре
     */
    public enum DocumentType {
        FILE,               // Загруженный файл
        ANALYTICS,          // Аналитика
        REQUIREMENT,        // Требование
        DESIGN,             // Дизайн
        API_SPEC,           // API спецификация
        TECHNICAL_SPEC,     // Техническая спецификация
        USER_STORY,         // User Story
        BUG_REPORT,         // Баг-репорт
        CHANGE_REQUEST,     // Запрос на изменение
        MEETING_NOTES,      // Заметки с встречи
        DECISION_LOG        // Лог решений
    }

    /**
     * Системы-источники документов
     */
    public enum SourceSystem {
        CONFLUENCE,         // Confluence
        JIRA,               // Jira
        GIT,                // Git репозиторий
        FILE,               // Загруженный файл
        MANUAL,             // Ручной ввод
        KNOWLEDGE_BASE,     // База знаний
        EXTERNAL_API        // Внешний API
    }

    /**
     * Статус документа
     */
    public enum DocumentStatus {
        ACTIVE,             // Активен
        ARCHIVED,           // Архивирован
        DEPRECATED,         // Устарел
        DRAFT               // Черновик
    }

    /**
     * Проверяет, является ли документ активным
     */
    public boolean isActive() {
        return status == DocumentStatus.ACTIVE;
    }
}
