package com.example.ragollama.monitor.dto;

import com.example.ragollama.consciousness.model.AiEmotionStateHistory;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/**
 * DTO для представления одной исторической записи об "эмоциональном" состоянии AI.
 *
 * @param confidence   Уверенность (0.0 - 1.0).
 * @param curiosity    Любопытство (0.0 - 1.0).
 * @param fatigue      Усталость (0.0 - 1.0).
 * @param satisfaction Удовлетворение (0.0 - 1.0).
 * @param boredom      Скука (0.0 - 1.0).
 * @param growth       Накопленное стремление к росту.
 * @param timestamp    Временная метка записи.
 */
@Schema(description = "Историческая запись об эмоциональном состоянии AI")
public record EmotionStateHistoryDto(
        double confidence,
        double curiosity,
        double fatigue,
        double satisfaction,
        double boredom,
        double growth,
        OffsetDateTime timestamp
) {
    /**
     * Фабричный метод для преобразования доменной сущности {@link AiEmotionStateHistory} в DTO.
     *
     * @param entity Сущность для преобразования.
     * @return Новый экземпляр DTO.
     */
    public static EmotionStateHistoryDto fromEntity(AiEmotionStateHistory entity) {
        return new EmotionStateHistoryDto(
                entity.getConfidence(),
                entity.getCuriosity(),
                entity.getFatigue(),
                entity.getSatisfaction(),
                entity.getBoredom(),
                entity.getGrowth(),
                entity.getUpdatedAt()
        );
    }
}
