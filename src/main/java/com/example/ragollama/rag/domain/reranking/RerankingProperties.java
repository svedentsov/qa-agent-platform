package com.example.ragollama.rag.domain.reranking;

import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Типобезопасная конфигурация для управления сервисом переранжирования и его стратегиями.
 * <p>
 * Позволяет включать/выключать и настраивать каждую стратегию через {@code application.yml}.
 *
 * @param enabled    Глобальный флаг для включения/выключения всего сервиса переранжирования.
 * @param strategies Конфигурации для отдельных стратегий.
 */
@Validated
@ConfigurationProperties(prefix = "app.reranking")
public record RerankingProperties(
        boolean enabled,
        @NotNull Strategies strategies
) {
    /**
     * Конфигурация для всех доступных стратегий.
     */
    public record Strategies(
            @NotNull KeywordBoost keywordBoost,
            @NotNull Diversity diversity,
            @NotNull ValueBoost valueBoost
    ) {
    }

    /**
     * Настройки для стратегии повышения оценки по ключевым словам.
     *
     * @param enabled     Включает/выключает стратегию.
     * @param boostFactor Коэффициент, на который умножается количество совпадений.
     */
    public record KeywordBoost(boolean enabled, double boostFactor) {
    }

    /**
     * Настройки для стратегии MMR (Maximal Marginal Relevance).
     *
     * @param enabled Включает/выключает стратегию.
     * @param lambda  Коэффициент баланса между релевантностью и разнообразием (0.0 до 1.0).
     */
    public record Diversity(boolean enabled, double lambda) {
    }

    /**
     * Настройки для стратегии повышения оценки на основе ценности документа.
     *
     * @param enabled     Включает/выключает стратегию.
     * @param boostFactor Максимальный "буст", который может дать эта стратегия.
     */
    public record ValueBoost(boolean enabled, double boostFactor) {
    }
}
