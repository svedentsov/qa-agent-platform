package com.example.ragollama.agent.dashboard.domain;

import com.example.ragollama.agent.dashboard.model.AgentExecutionEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Сервис для отслеживания использования токенов агентами.
 * Вынесен из AgentMetricsService для separation of concerns.
 */
@Slf4j
@Service
public class TokenUsageService {

    @Value("${app.finops.costs.input:0.0005}")
    private double inputCostPer1k;

    @Value("${app.finops.costs.output:0.0015}")
    private double outputCostPer1k;

    // Хранилище использования токенов
    private final Map<String, TokenUsageRecord> tokenUsageRecords = new ConcurrentHashMap<>();

    /**
     * Запись использования токенов
     */
    public void recordUsage(String executionId, String agentId, String agentName,
                          String modelName, int inputTokens, int outputTokens, long durationMs) {
        String key = executionId;
        
        int totalTokens = inputTokens + outputTokens;
        double cost = calculateCost(inputTokens, outputTokens);
        
        TokenUsageRecord record = TokenUsageRecord.builder()
                .executionId(executionId)
                .agentId(agentId)
                .agentName(agentName)
                .modelName(modelName)
                .inputTokens(inputTokens)
                .outputTokens(outputTokens)
                .totalTokens(totalTokens)
                .inputCost(inputTokens / 1000.0 * inputCostPer1k)
                .outputCost(outputTokens / 1000.0 * outputCostPer1k)
                .totalCost(cost)
                .durationMs(durationMs)
                .timestamp(Instant.now())
                .build();
        
        tokenUsageRecords.put(key, record);
        
        log.debug("Token usage recorded for {}: {} tokens, ${}", agentName, totalTokens, cost);
    }

    /**
     * Получение агрегированной статистики по токенам
     */
    public TokenUsageAggregation getAggregation(Instant start, Instant end) {
        List<TokenUsageRecord> records = tokenUsageRecords.values().stream()
                .filter(r -> !r.getTimestamp().isBefore(start) && !r.getTimestamp().isAfter(end))
                .collect(Collectors.toList());

        if (records.isEmpty()) {
            return TokenUsageAggregation.empty();
        }

        long totalInput = records.stream().mapToLong(TokenUsageRecord::getInputTokens).sum();
        long totalOutput = records.stream().mapToLong(TokenUsageRecord::getOutputTokens).sum();
        long totalTokens = totalInput + totalOutput;
        double totalCost = records.stream().mapToDouble(TokenUsageRecord::getTotalCost).sum();
        long totalDuration = records.stream().mapToLong(TokenUsageRecord::getDurationMs).sum();

        // Группировка по агентам
        Map<String, AgentTokenUsage> byAgent = records.stream()
                .collect(Collectors.groupingBy(
                        TokenUsageRecord::getAgentId,
                        Collectors.collectingAndThen(
                                Collectors.toList(),
                                list -> {
                                    long in = list.stream().mapToLong(TokenUsageRecord::getInputTokens).sum();
                                    long out = list.stream().mapToLong(TokenUsageRecord::getOutputTokens).sum();
                                    return AgentTokenUsage.builder()
                                            .agentId(list.get(0).getAgentId())
                                            .agentName(list.get(0).getAgentName())
                                            .inputTokens(in)
                                            .outputTokens(out)
                                            .totalTokens(in + out)
                                            .totalCost(list.stream().mapToDouble(TokenUsageRecord::getTotalCost).sum())
                                            .executionCount(list.size())
                                            .build();
                                }
                        )
                ));

        // Группировка по моделям
        Map<String, ModelTokenUsage> byModel = records.stream()
                .filter(r -> r.getModelName() != null)
                .collect(Collectors.groupingBy(
                        TokenUsageRecord::getModelName,
                        Collectors.collectingAndThen(
                                Collectors.toList(),
                                list -> {
                                    long in = list.stream().mapToLong(TokenUsageRecord::getInputTokens).sum();
                                    long out = list.stream().mapToLong(TokenUsageRecord::getOutputTokens).sum();
                                    return ModelTokenUsage.builder()
                                            .modelName(list.get(0).getModelName())
                                            .inputTokens(in)
                                            .outputTokens(out)
                                            .totalTokens(in + out)
                                            .totalCost(list.stream().mapToDouble(TokenUsageRecord::getTotalCost).sum())
                                            .executionCount(list.size())
                                            .build();
                                }
                        )
                ));

        return TokenUsageAggregation.builder()
                .totalInputTokens(totalInput)
                .totalOutputTokens(totalOutput)
                .totalTokens(totalTokens)
                .totalCost(totalCost)
                .totalDurationMs(totalDuration)
                .executionCount(records.size())
                .avgCostPerExecution(records.isEmpty() ? 0 : totalCost / records.size())
                .byAgent(byAgent)
                .byModel(byModel)
                .build();
    }

    /**
     * Расчет стоимости
     */
    public double calculateCost(int inputTokens, int outputTokens) {
        return (inputTokens / 1000.0) * inputCostPer1k + 
               (outputTokens / 1000.0) * outputCostPer1k;
    }

    // Getters для cost per 1k
    public double getInputCostPer1k() {
        return inputCostPer1k;
    }

    public double getOutputCostPer1k() {
        return outputCostPer1k;
    }

    @lombok.Data
    @lombok.Builder
    public static class TokenUsageRecord {
        private String executionId;
        private String agentId;
        private String agentName;
        private String modelName;
        private long inputTokens;
        private long outputTokens;
        private long totalTokens;
        private double inputCost;
        private double outputCost;
        private double totalCost;
        private long durationMs;
        private Instant timestamp;
    }

    @lombok.Data
    @lombok.Builder
    public static class TokenUsageAggregation {
        private long totalInputTokens;
        private long totalOutputTokens;
        private long totalTokens;
        private double totalCost;
        private long totalDurationMs;
        private int executionCount;
        private double avgCostPerExecution;
        private Map<String, AgentTokenUsage> byAgent;
        private Map<String, ModelTokenUsage> byModel;

        public static TokenUsageAggregation empty() {
            return TokenUsageAggregation.builder()
                    .totalInputTokens(0)
                    .totalOutputTokens(0)
                    .totalTokens(0)
                    .totalCost(0)
                    .totalDurationMs(0)
                    .executionCount(0)
                    .avgCostPerExecution(0)
                    .byAgent(Collections.emptyMap())
                    .byModel(Collections.emptyMap())
                    .build();
        }
    }

    @lombok.Data
    @lombok.Builder
    public static class AgentTokenUsage {
        private String agentId;
        private String agentName;
        private long inputTokens;
        private long outputTokens;
        private long totalTokens;
        private double totalCost;
        private int executionCount;
    }

    @lombok.Data
    @lombok.Builder
    public static class ModelTokenUsage {
        private String modelName;
        private long inputTokens;
        private long outputTokens;
        private long totalTokens;
        private double totalCost;
        private int executionCount;
    }
}
