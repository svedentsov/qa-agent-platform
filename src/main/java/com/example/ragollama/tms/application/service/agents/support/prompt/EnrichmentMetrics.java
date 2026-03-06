package com.example.ragollama.tms.application.service.agents.support.prompt;

import lombok.Builder;
import lombok.Data;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/**
 * Метрики качества обогащения промптов.
 * <p>
 * Отслеживает эффективность каждого обогатителя и общее качество обогащения.
 */
@Data
@Builder
public class EnrichmentMetrics {

    /**
     * Имя обогатителя.
     */
    private String enricherName;

    /**
     * Время выполнения обогащения.
     */
    private Duration executionTime;

    /**
     * Длина промпта до обогащения.
     */
    private int inputLength;

    /**
     * Длина промпта после обогащения.
     */
    private int outputLength;

    /**
     * Количество добавленных символов.
     */
    private int addedLength;

    /**
     * Признак успешного обогащения.
     */
    private boolean success;

    /**
     * Сообщение об ошибке (если есть).
     */
    private String errorMessage;

    /**
     * Временная метка выполнения.
     */
    private Instant timestamp;

    /**
     * Дополнительные метрики специфичные для обогатителя.
     */
    @Builder.Default
    private Map<String, Object> additionalMetrics = new HashMap<>();

    /**
     * Вычисляет процент увеличения размера промпта.
     */
    public double getGrowthPercentage() {
        if (inputLength == 0) return 0;
        return ((double) addedLength / inputLength) * 100;
    }

    /**
     * Оценка качества обогащения (0-100).
     * <p>
     * Критерии:
     * - Успешность выполнения (40%)
     * - Время выполнения (30%)
     * - Добавленная ценность (30%)
     */
    public double getQualityScore() {
        double score = 0;

        // Успешность (40%)
        score += success ? 40 : 0;

        // Время выполнения (30%) - до 500мс = 30, больше = меньше
        if (success && executionTime != null) {
            long millis = executionTime.toMillis();
            if (millis <= 100) {
                score += 30;
            } else if (millis <= 300) {
                score += 25;
            } else if (millis <= 500) {
                score += 20;
            } else if (millis <= 1000) {
                score += 10;
            } else {
                score += 5;
            }
        }

        // Добавленная ценность (30%) - оптимальный рост 20-50%
        if (success && addedLength > 0) {
            double growth = getGrowthPercentage();
            if (growth >= 20 && growth <= 50) {
                score += 30;
            } else if (growth >= 10 && growth <= 70) {
                score += 25;
            } else if (growth >= 5 && growth <= 100) {
                score += 20;
            } else if (growth > 0) {
                score += 10;
            }
        }

        return score;
    }

    /**
     * Статический метод для создания метрик ошибки.
     */
    public static EnrichmentMetrics error(String enricherName, String errorMessage, Duration executionTime) {
        return EnrichmentMetrics.builder()
                .enricherName(enricherName)
                .success(false)
                .errorMessage(errorMessage)
                .executionTime(executionTime)
                .timestamp(Instant.now())
                .build();
    }

    /**
     * Статический метод для создания успешных метрик.
     */
    public static EnrichmentMetrics success(String enricherName, int inputLength, int outputLength, 
                                            Duration executionTime, Map<String, Object> additionalMetrics) {
        return EnrichmentMetrics.builder()
                .enricherName(enricherName)
                .success(true)
                .inputLength(inputLength)
                .outputLength(outputLength)
                .addedLength(outputLength - inputLength)
                .executionTime(executionTime)
                .timestamp(Instant.now())
                .additionalMetrics(additionalMetrics != null ? additionalMetrics : new HashMap<>())
                .build();
    }
}