package com.example.ragollama.monitor.dto;

import com.example.ragollama.consciousness.AiConsciousnessLog;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * DTO для представления записи из журнала "сознания" AI.
 *
 * @param id              Уникальный ID записи.
 * @param logEntry        Текст "внутреннего монолога".
 * @param triggeringEvent Событие, вызвавшее рефлексию.
 * @param createdAt       Время создания.
 */
@Schema(description = "Запись из журнала 'сознания' AI")
public record AiConsciousnessLogDto(
        UUID id,
        String logEntry,
        String triggeringEvent,
        OffsetDateTime createdAt
) {
    /**
     * Фабричный метод для преобразования доменной сущности в DTO.
     *
     * @param entity Сущность для преобразования.
     * @return Новый экземпляр DTO.
     */
    public static AiConsciousnessLogDto fromEntity(AiConsciousnessLog entity) {
        return new AiConsciousnessLogDto(
                entity.getId(),
                entity.getLogEntry(),
                entity.getTriggeringEvent(),
                entity.getCreatedAt()
        );
    }
}
