package com.svedentsov.qa.tms.domain.requirement.entity;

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
 * Сущность "Требование" для матрицы трассировки.
 * <p>
 * Требования извлекаются AI из документов (файлов или Knowledge Base)
 * и могут быть утверждены или отклонены пользователем.
 */
@Table("requirements")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Requirement {

    @Id
    private UUID id;

    @Column("project_id")
    private UUID projectId;

    @Column("title")
    private String title;

    @Column("description")
    private String description;

    /**
     * Тип требования: FUNCTIONAL, NON_FUNCTIONAL, BUSINESS_RULE, CONSTRAINT
     */
    @Column("type")
    @Builder.Default
    private RequirementType type = RequirementType.FUNCTIONAL;

    /**
     * Приоритет требования
     */
    @Column("priority")
    @Builder.Default
    private RequirementPriority priority = RequirementPriority.MEDIUM;

    /**
     * Тип источника: FILE, KNOWLEDGE_BASE, MANUAL
     */
    @Column("source_type")
    private SourceType sourceType;

    /**
     * ID источника (файла или страницы базы знаний)
     */
    @Column("source_id")
    private UUID sourceId;

    /**
     * Ссылка на источник (имя файла, URL и т.д.)
     */
    @Column("source_reference")
    private String sourceReference;

    /**
     * Уверенность AI при извлечении (0.0 - 1.0)
     */
    @Column("confidence")
    private Float confidence;

    /**
     * Статус жизненного цикла требования
     */
    @Column("status")
    @Builder.Default
    private RequirementStatus status = RequirementStatus.DRAFT;

    /**
     * Дополнительные метаданные в JSON формате
     */
    @Column("metadata")
    private String metadata;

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

    @Column("approved_by")
    private String approvedBy;

    @Column("approved_at")
    private OffsetDateTime approvedAt;

    /**
     * Количество входных токенов LLM при извлечении
     */
    @Column("input_tokens")
    private Long inputTokens;

    /**
     * Количество выходных токенов LLM при извлечении
     */
    @Column("output_tokens")
    private Long outputTokens;

    /**
     * Время генерации в миллисекундах
     */
    @Column("generation_duration_ms")
    private Long generationDurationMs;

    // ==================== Domain Methods ====================

    /**
     * Утверждает требование.
     */
    public void approve(String approver) {
        this.status = RequirementStatus.APPROVED;
        this.approvedBy = approver;
        this.approvedAt = OffsetDateTime.now();
        this.updatedAt = OffsetDateTime.now();
    }

    /**
     * Отклоняет требование.
     */
    public void reject() {
        this.status = RequirementStatus.DRAFT;
        this.updatedAt = OffsetDateTime.now();
    }

    /**
     * Проверяет, является ли требование новым (не рассмотренным).
     */
    public boolean isNew() {
        return status == RequirementStatus.DRAFT || status == RequirementStatus.NEW;
    }

    /**
     * Проверяет, является ли требование утверждённым.
     */
    public boolean isApproved() {
        return status == RequirementStatus.APPROVED || status == RequirementStatus.ACTIVE;
    }

    // ==================== Enums ====================

    /**
     * Тип требования.
     */
    public enum RequirementType {
        FUNCTIONAL,       // Функциональное требование
        NON_FUNCTIONAL,   // Нефункциональное требование
        BUSINESS_RULE,    // Бизнес-правило
        CONSTRAINT,       // Ограничение
        SECURITY,         // Требование безопасности
        PERFORMANCE,      // Требование производительности
        USABILITY,        // Требование удобства использования
        AVAILABILITY      // Требование доступности
    }

    /**
     * Приоритет требования.
     */
    public enum RequirementPriority {
        CRITICAL,  // Критический
        HIGH,      // Высокий
        MEDIUM,    // Средний
        LOW,       // Низкий
        OPTIONAL   // Опциональный
    }

    /**
     * Статус жизненного цикла требования.
     */
    public enum RequirementStatus {
        DRAFT,
        DETAILING,
        EDITING,
        PENDING_APPROVAL,
        APPROVED,
        ACTIVE,
        ARCHIVED,
        NEW,       // Новое, не рассмотренное
        REJECTED   // Отклонено
    }

    /**
     * Тип источника требования.
     */
    public enum SourceType {
        FILE,           // Загруженный файл
        KNOWLEDGE_BASE, // Страница базы знаний
        MANUAL          // Создано вручную
    }
}
