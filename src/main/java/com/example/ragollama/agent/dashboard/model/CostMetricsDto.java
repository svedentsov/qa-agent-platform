package com.example.ragollama.agent.dashboard.model;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * DTO для отображения метрик стоимости агентов.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Метрики стоимости агентов")
public class CostMetricsDto {

    @Schema(description = "Общая стоимость за период (USD)")
    private double totalCostUsd;

    @Schema(description = "Общее количество токенов")
    private long totalTokens;

    @Schema(description = "Входные токены")
    private long inputTokens;

    @Schema(description = "Выходные токены")
    private long outputTokens;

    @Schema(description = "Стоимость за 1K входных токенов (USD)")
    private double inputCostPer1k;

    @Schema(description = "Стоимость за 1K выходных токенов (USD)")
    private double outputCostPer1k;

    @Schema(description = "Количество выполнений")
    private int executionCount;

    @Schema(description = "Средняя стоимость за выполнение (USD)")
    private double avgCostPerExecution;

    @Schema(description = "Стоимость по агентам")
    private List<AgentCostBreakdown> costByAgent;

    @Schema(description = "Стоимость по моделям")
    private Map<String, Double> costByModel;

    @Schema(description = "Стоимость по дням (для графиков)")
    private List<DailyCost> dailyCosts;

    @Schema(description = "Тренд стоимости (по сравнению с предыдущим периодом)")
    private CostTrend trend;

    @Schema(description = "Информация о квотах")
    private QuotaInfo quotaInfo;

    @Schema(description = "Временной период")
    private Instant periodStart;

    @Schema(description = "Временной период")
    private Instant periodEnd;

    /**
     * Разбивка стоимости по агенту
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AgentCostBreakdown {
        private String agentId;
        private String agentName;
        private String agentLevel;
        private double costUsd;
        private long tokens;
        private int executionCount;
        private double percentage;
    }

    /**
     * Ежедневная стоимость
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class DailyCost {
        private Instant date;
        private double costUsd;
        private long tokens;
        private int executions;
    }

    /**
     * Тренд стоимости
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CostTrend {
        private double percentChange;
        private TrendDirection direction; // UP, DOWN, STABLE
        private double previousPeriodCost;
        private double currentPeriodCost;
    }

    public enum TrendDirection {
        UP, DOWN, STABLE
    }

    /**
     * Информация о квотах
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class QuotaInfo {
        private long monthlyTokenLimit;
        private long currentMonthTokens;
        private double monthlyCostLimit;
        private double currentMonthCost;
        private double usagePercentage;
        private boolean isQuotaExceeded;
    }
}
