package com.svedentsov.qa.agent.dashboard.domain;

import com.svedentsov.qa.agent.dashboard.model.AgentExecutionEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Сервис для детектирования аномалий в метриках агентов.
 * Использует статистический анализ (Z-score) для выявления аномалий.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AnomalyDetectionService {

    // Z-score порог для определения аномалии (2 стандартных отклонения)
    private static final double Z_SCORE_THRESHOLD = 2.0;

    // Хранилище базовых метрик (baseline) для каждого агента и метрики
    private final Map<String, BaselineMetrics> baselines = new ConcurrentHashMap<>();

    // Минимальное количество выборок для расчета baseline
    private static final int MIN_SAMPLES_FOR_BASELINE = 10;

    // Хранилище последних значений для расчета аномалий
    private final Map<String, List<MetricValue>> recentMetrics = new ConcurrentHashMap<>();

    /**
     * Запись метрики и проверка на аномалию
     */
    public Mono<AnomalyResult> checkForAnomaly(String agentId, String metricName, double value) {
        return Mono.fromCallable(() -> detectAnomaly(agentId, metricName, value));
    }

    private AnomalyResult detectAnomaly(String agentId, String metricName, double value) {
            String key = agentId + ":" + metricName;

            // Добавляем значение в недавние метрики
            recentMetrics.computeIfAbsent(key, k -> Collections.synchronizedList(new LinkedList<>()))
                    .add(new MetricValue(value, Instant.now()));

            // Ограничиваем размер списка
            List<MetricValue> metrics = recentMetrics.get(key);
            while (metrics.size() > 1000) {
                metrics.remove(0);
            }

            // Проверяем на аномалию
            BaselineMetrics baseline = baselines.get(key);
            if (baseline != null && baseline.getSampleCount() >= MIN_SAMPLES_FOR_BASELINE) {
                double zScore = calculateZScore(value, baseline.getMean(), baseline.getStdDev());

                if (Math.abs(zScore) > Z_SCORE_THRESHOLD) {
                    AnomalyType type = determineAnomalyType(metricName, value, baseline);
                    return AnomalyResult.builder()
                            .isAnomaly(true)
                            .agentId(agentId)
                            .metricName(metricName)
                            .currentValue(value)
                            .zScore(zScore)
                            .expectedMin(baseline.getMean() - 2 * baseline.getStdDev())
                            .expectedMax(baseline.getMean() + 2 * baseline.getStdDev())
                            .deviationPercent(Math.abs((value - baseline.getMean()) / baseline.getMean()) * 100)
                            .anomalyType(type)
                            .baselineMean(baseline.getMean())
                            .baselineStdDev(baseline.getStdDev())
                            .detectedAt(Instant.now())
                            .build();
                }
            }

            // Обновляем baseline
            updateBaseline(key, value);

            return AnomalyResult.builder()
                    .isAnomaly(false)
                    .agentId(agentId)
                    .metricName(metricName)
                    .currentValue(value)
                    .build();
    }

    /**
     * Проверка всех активных агентов на аномалии
     */
    public Mono<List<AnomalyResult>> checkAllAgentsForAnomalies(List<AgentExecutionEvent> events) {
        return Mono.fromCallable(() -> {
            List<AnomalyResult> anomalies = new ArrayList<>();

            // Группируем события по агентам
            Map<String, List<AgentExecutionEvent>> byAgent = events.stream()
                    .collect(Collectors.groupingBy(AgentExecutionEvent::getAgentId));

            for (Map.Entry<String, List<AgentExecutionEvent>> entry : byAgent.entrySet()) {
                String agentId = entry.getKey();
                List<AgentExecutionEvent> agentEvents = entry.getValue();

                // Проверяем различные метрики
                checkLatency(agentId, agentEvents, anomalies);
                checkErrorRate(agentId, agentEvents, anomalies);
                checkTokenUsage(agentId, agentEvents, anomalies);
                checkCost(agentId, agentEvents, anomalies);
            }

            return anomalies;
        });
    }

    /**
     * Проверка аномалий в задержке
     */
    private void checkLatency(String agentId, List<AgentExecutionEvent> events, List<AnomalyResult> anomalies) {
        OptionalDouble avgLatency = events.stream()
                .filter(e -> e.getDurationMs() != null)
                .mapToLong(AgentExecutionEvent::getDurationMs)
                .average();

        if (avgLatency.isPresent()) {
            AnomalyResult result = detectAnomaly(agentId, "latency", avgLatency.getAsDouble());
            if (result != null && result.isAnomaly()) {
                anomalies.add(result);
            }
        }
    }

    /**
     * Проверка аномалий в проценте ошибок
     */
    private void checkErrorRate(String agentId, List<AgentExecutionEvent> events, List<AnomalyResult> anomalies) {
        if (events.isEmpty()) return;

        long failed = events.stream()
                .filter(e -> e.getStatus() == AgentExecutionEvent.ExecutionStatus.FAILED)
                .count();

        double errorRate = (double) failed / events.size() * 100;

        AnomalyResult result = detectAnomaly(agentId, "error_rate", errorRate);
        if (result != null && result.isAnomaly()) {
            anomalies.add(result);
        }
    }

    /**
     * Проверка аномалий в использовании токенов
     */
    private void checkTokenUsage(String agentId, List<AgentExecutionEvent> events, List<AnomalyResult> anomalies) {
        OptionalDouble avgTokens = events.stream()
                .filter(e -> e.getTotalTokens() != null)
                .mapToInt(AgentExecutionEvent::getTotalTokens)
                .average();

        if (avgTokens.isPresent()) {
            AnomalyResult result = detectAnomaly(agentId, "token_usage", avgTokens.getAsDouble());
            if (result != null && result.isAnomaly()) {
                anomalies.add(result);
            }
        }
    }

    /**
     * Проверка аномалий в стоимости
     */
    private void checkCost(String agentId, List<AgentExecutionEvent> events, List<AnomalyResult> anomalies) {
        OptionalDouble avgCost = events.stream()
                .filter(e -> e.getCostUsd() != null)
                .mapToDouble(AgentExecutionEvent::getCostUsd)
                .average();

        if (avgCost.isPresent()) {
            AnomalyResult result = detectAnomaly(agentId, "cost", avgCost.getAsDouble());
            if (result != null && result.isAnomaly()) {
                anomalies.add(result);
            }
        }
    }

    /**
     * Обновление базовых метрик
     */
    private synchronized void updateBaseline(String key, double value) {
        BaselineMetrics baseline = baselines.computeIfAbsent(key, k -> new BaselineMetrics());
        baseline.addValue(value);
    }

    /**
     * Расчет Z-score
     */
    private double calculateZScore(double value, double mean, double stdDev) {
        if (stdDev == 0) return 0;
        return (value - mean) / stdDev;
    }

    /**
     * Определение типа аномалии
     */
    private AnomalyType determineAnomalyType(String metricName, double value, BaselineMetrics baseline) {
        double deviation = (value - baseline.getMean()) / baseline.getMean();

        return switch (metricName) {
            case "latency" -> deviation > 0 ? AnomalyType.HIGH_LATENCY : AnomalyType.LOW_LATENCY;
            case "error_rate" -> value > baseline.getMean() ? AnomalyType.HIGH_ERROR_RATE : AnomalyType.LOW_ERROR_RATE;
            case "token_usage" ->
                    value > baseline.getMean() ? AnomalyType.HIGH_TOKEN_USAGE : AnomalyType.LOW_TOKEN_USAGE;
            case "cost" -> value > baseline.getMean() ? AnomalyType.HIGH_COST : AnomalyType.LOW_COST;
            default -> AnomalyType.UNKNOWN;
        };
    }

    /**
     * Получение текущих baseline метрик для агента
     */
    public Map<String, BaselineMetrics> getBaselinesForAgent(String agentId) {
        return baselines.entrySet().stream()
                .filter(e -> e.getKey().startsWith(agentId + ":"))
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    /**
     * Сброс baseline для агента
     */
    public void resetBaseline(String agentId) {
        baselines.keySet().removeIf(key -> key.startsWith(agentId + ":"));
        recentMetrics.keySet().removeIf(key -> key.startsWith(agentId + ":"));
        log.info("Baseline reset for agent: {}", agentId);
    }

    /**
     * Класс для хранения метрики
     */
    private static class MetricValue {
        final double value;
        final Instant timestamp;

        MetricValue(double value, Instant timestamp) {
            this.value = value;
            this.timestamp = timestamp;
        }
    }

    /**
     * Класс для хранения базовых метрик
     */
    public static class BaselineMetrics {
        private double sum = 0;
        private double sumSq = 0;
        private int count = 0;
        private double min = Double.MAX_VALUE;
        private double max = Double.MIN_VALUE;

        public synchronized void addValue(double value) {
            sum += value;
            sumSq += value * value;
            count++;
            min = Math.min(min, value);
            max = Math.max(max, value);
        }

        public synchronized double getMean() {
            return count > 0 ? sum / count : 0;
        }

        public synchronized double getVariance() {
            if (count < 2) return 0;
            double mean = getMean();
            return (sumSq / count) - (mean * mean);
        }

        public synchronized double getStdDev() {
            double variance = getVariance();
            return variance > 0 ? Math.sqrt(variance) : 0;
        }

        public synchronized int getSampleCount() {
            return count;
        }

        public synchronized double getMin() {
            return min == Double.MAX_VALUE ? 0 : min;
        }

        public synchronized double getMax() {
            return max == Double.MIN_VALUE ? 0 : max;
        }
    }

    /**
     * Результат проверки аномалии
     */
    @lombok.Data
    @lombok.Builder
    public static class AnomalyResult {
        private boolean isAnomaly;
        private String agentId;
        private String metricName;
        private double currentValue;
        private double zScore;
        private double expectedMin;
        private double expectedMax;
        private double deviationPercent;
        private AnomalyType anomalyType;
        private double baselineMean;
        private double baselineStdDev;
        private Instant detectedAt;
    }

    /**
     * Типы аномалий
     */
    public enum AnomalyType {
        HIGH_LATENCY,
        LOW_LATENCY,
        HIGH_ERROR_RATE,
        LOW_ERROR_RATE,
        HIGH_TOKEN_USAGE,
        LOW_TOKEN_USAGE,
        HIGH_COST,
        LOW_COST,
        BUDGET_EXCEEDED,
        UNKNOWN
    }
}
