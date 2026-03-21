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
 * Универсальная таблица связей между сущностями для отслеживания (Traceability).
 * Позволяет отслеживать связи между тест-кейсами, документами, требованиями и другими сущностями.
 */
@Table("traceability_links")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TraceabilityLink {

    @Id
    private UUID id;

    // === Source entity (от кого связь) ===

    @Column("source_entity_type")
    private EntityType sourceEntityType;

    @Column("source_entity_id")
    private UUID sourceEntityId;

    // === Target entity (к кому связь) ===

    @Column("target_entity_type")
    private EntityType targetEntityType;

    @Column("target_entity_id")
    private UUID targetEntityId;

    // === Тип связи ===

    @Column("link_type")
    private LinkType linkType;

    // === Метаданные связи ===

    /**
     * Сила связи (0.0 - 1.0) для ML-ранжирования
     */
    @Column("strength")
    @Builder.Default
    private Float strength = 1.0f;

    /**
     * Уверенность в связи (для AI-generated связей)
     */
    @Column("confidence")
    @Builder.Default
    private Float confidence = 1.0f;

    /**
     * Ручная или автоматическая связь
     */
    @Column("is_manual")
    @Builder.Default
    private Boolean isManual = false;

    /**
     * Дополнительный контекст {reason, evidence, snippet}
     */
    @Column("context")
    private Json context;

    // === Версионирование ===

    @Column("version")
    @Builder.Default
    private Integer version = 1;

    @Column("valid_from")
    private OffsetDateTime validFrom;

    /**
     * NULL = активная связь, NOT NULL = историческая
     */
    @Column("valid_to")
    private OffsetDateTime validTo;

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
     * Типы сущностей, которые могут участвовать в связях
     */
    public enum EntityType {
        TEST_CASE,          // Тест-кейс
        KNOWLEDGE_PAGE,     // Страница базы знаний
        DOCUMENT,           // Документ из реестра
        REQUIREMENT,        // Требование
        JIRA_TASK,          // Задача в Jira
        ANALYTICS_REPORT,   // Аналитический отчёт
        API_SPEC,           // API спецификация
        DESIGN_DOC          // Дизайн-документ
    }

    /**
     * Типы связей между сущностями
     */
    public enum LinkType {
        // Тест-кейс -> Документ/Требование
        DERIVED_FROM,       // Тест-кейс создан на основе документа
        VALIDATES,          // Тест-кейс проверяет требование
        COVERS,             // Тест-кейс покрывает функциональность

        // Документ -> Документ
        REFERENCES,         // Документ ссылается на другой
        IMPLEMENTS,         // Документ реализует другой
        SUPERSEDES,         // Документ заменяет другой

        // Документ -> Тест-кейс (обратные связи)
        TESTED_BY,          // Документ проверяется тест-кейсом
        COVERED_BY,         // Документ покрывается тест-кейсом

        // Специальные
        RELATED_TO,         // Общая связь
        DEPENDS_ON,         // Зависимость
        BLOCKS,             // Блокировка
        DUPLICATE_OF        // Дубликат
    }

    /**
     * Проверяет, является ли связь активной
     */
    public boolean isActive() {
        return validTo == null;
    }

    /**
     * Проверяет, является ли связь AI-сгенерированной
     */
    public boolean isAiGenerated() {
        return !Boolean.TRUE.equals(isManual);
    }
}