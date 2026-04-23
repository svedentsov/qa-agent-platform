package com.svedentsov.qa.agent.dashboard.model;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Сводка метрик агентов для дашборда.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Сводка метрик агентов")
public class AgentMetricsSummary {

    @Schema(description = "Общее количество агентов")
    private int totalAgents;

    @Schema(description = "Количество активных агентов")
    private int activeAgents;

    @Schema(description = "Количество выполняющихся агентов")
    private int runningAgents;

    @Schema(description = "Количество ожидающих агентов")
    private int queuedAgents;

    @Schema(description = "Общее количество выполнений за период")
    private long totalExecutions;

    @Schema(description = "Успешных выполнений")
    private long successfulExecutions;

    @Schema(description = "Неудачных выполнений")
    private long failedExecutions;

    @Schema(description = "Процент успеха")
    private double successRate;

    @Schema(description = "Общее время выполнения (ms)")
    private long totalDurationMs;

    @Schema(description = "Среднее время выполнения (ms)")
    private double avgDurationMs;

    @Schema(description = "Общее количество токенов")
    private long totalTokens;

    @Schema(description = "Общая стоимость (USD)")
    private double totalCostUsd;

    @Schema(description = "Метрики по агентам")
    private List<AgentMetricItem> agentMetrics;

    @Schema(description = "Метрики по моделям")
    private Map<String, ModelMetrics> modelMetrics;

    @Schema(description = "Временной период")
    private TimeRange timeRange;

    @Schema(description = "Время генерации отчета")
    private Instant generatedAt;

    /**
     * Метрики отдельного агента
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @Schema(description = "Метрики конкретного агента")
    public static class AgentMetricItem {
        private String agentId;
        private String agentName;
        private String agentLevel;
        private long executionCount;
        private double successRate;
        private double avgDurationMs;
        private long totalTokens;
        private double totalCostUsd;
        private AgentExecutionEvent.ExecutionStatus lastStatus;
        private Instant lastExecutedAt;
    }

    /**
     * Метрики по модели LLM
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @Schema(description = "Метрики по модели LLM")
    public static class ModelMetrics {
        private String modelName;
        private long executionCount;
        private long successfulExecutions;
        private double successRate;
        private double avgDurationMs;
        private long totalTokens;
        private double totalCostUsd;
        private double costPer1kTokens;
    }

    /**
     * Временной диапазон
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @Schema(description = "Временной диапазон")
    public static class TimeRange {
        private Instant start;
        private Instant end;
        private String granularity; // hourly, daily, weekly
    }
}
