package com.example.ragollama.tms.domain.integration.entity;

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
 * История изменений связей для аудита.
 * Записывает все события создания, обновления и удаления связей.
 */
@Table("traceability_history")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TraceabilityHistory {

    @Id
    private UUID id;

    // === Связь ===

    /**
     * ID связи, к которой относится событие
     */
    @Column("link_id")
    private UUID linkId;

    // === Событие ===

    /**
     * Тип события
     */
    @Column("event_type")
    private EventType eventType;

    /**
     * Старые значения полей (до изменения)
     */
    @Column("old_values")
    private Json oldValues;

    /**
     * Новые значения полей (после изменения)
     */
    @Column("new_values")
    private Json newValues;

    // === Контекст изменения ===

    /**
     * Причина изменения
     */
    @Column("change_reason")
    private String changeReason;

    /**
     * Источник изменения
     */
    @Column("change_source")
    private ChangeSource changeSource;

    // === Аудит ===

    @Column("changed_by")
    private String changedBy;

    @CreatedDate
    @Column("changed_at")
    private OffsetDateTime changedAt;

    /**
     * Типы событий истории
     */
    public enum EventType {
        CREATED,    // Связь создана
        UPDATED,    // Связь обновлена
        DELETED,    // Связь удалена (деактивирована)
        RESTORED,   // Связь восстановлена
        VERSIONED   // Создана новая версия связи
    }

    /**
     * Источники изменений
     */
    public enum ChangeSource {
        MANUAL,         // Ручное изменение пользователем
        AUTO_MERGE,     // Автоматическое слияние
        AI_SUGGESTION,  // AI-предложение
        SYSTEM          // Системное изменение
    }
}