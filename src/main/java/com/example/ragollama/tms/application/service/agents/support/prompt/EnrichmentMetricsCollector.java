package com.example.ragollama.tms.application.service.agents.support.prompt;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.stream.Collectors;

/**
 * Коллектор метрик качества обогащения промптов.
 * <p>
 * Функциональность:
 * - Сбор метрик по каждому обогатителю
 * - Агрегация статистики за период
 * - Выявление аномалий и проблем
 * - Предоставление отчётов для мониторинга
 */
@Slf4j
@Component
public class EnrichmentMetricsCollector {

    /**
     * Максимальное количество метрик в памяти (per enricher).
     */
    private static final int MAX_METRICS_PER_ENRICHER = 1000;

    /**
     * Хранилище метрик по имени обогатителя.
     */
    private final Map<String, Queue<EnrichmentMetrics>> metricsStore = new ConcurrentHashMap<>();

    /**
     * Время последней очистки.
     */
    private volatile Instant lastCleanup = Instant.now();

    /**
     * Записывает метрики обогащения.
     */
    public void record(EnrichmentMetrics metrics) {
        if (metrics == null || metrics.getEnricherName() == null) {
            return;
        }

        String enricherName = metrics.getEnricherName();
        metricsStore.computeIfAbsent(enricherName, k -> new ConcurrentLinkedQueue<>())
                .offer(metrics);

        // Периодическая очистка старых метрик
        if (Instant.now().isAfter(lastCleanup.plus(Duration.ofHours(1)))) {
            cleanup();
        }

        // Ограничение размера
        Queue<EnrichmentMetrics> queue = metricsStore.get(enricherName);
        while (queue.size() > MAX_METRICS_PER_ENRICHER) {
            queue.poll();
        }

        log.debug("Recorded metrics for {}: qualityScore={:.1f}, time={}ms",
                enricherName, metrics.getQualityScore(), 
                metrics.getExecutionTime() != null ? metrics.getExecutionTime().toMillis() : 0);
    }

    /**
     * Записывает успешное обогащение.
     */
    public void recordSuccess(String enricherName, int inputLength, int outputLength, 
                              Duration executionTime, Map<String, Object> additionalMetrics) {
        EnrichmentMetrics metrics = EnrichmentMetrics.success(
                enricherName, inputLength, outputLength, executionTime, additionalMetrics);
        record(metrics);
    }

    /**
     * Записывает ошибку обогащения.
     */
    public void recordError(String enricherName, String errorMessage, Duration executionTime) {
        EnrichmentMetrics metrics = EnrichmentMetrics.error(enricherName, errorMessage, executionTime);
        record(metrics);
    }

    /**
     * Возвращает агрегированную статистику по обогатителю.
     */
    public EnricherStatistics getStatistics(String enricherName) {
        Queue<EnrichmentMetrics> metrics = metricsStore.get(enricherName);
        if (metrics == null || metrics.isEmpty()) {
            return EnricherStatistics.empty(enricherName);
        }

        return calculateStatistics(enricherName, new ArrayList<>(metrics));
    }

    /**
     * Возвращает статистику по всем обогатителям.
     */
    public Map<String, EnricherStatistics> getAllStatistics() {
        return metricsStore.entrySet().stream()
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        e -> calculateStatistics(e.getKey(), new ArrayList<>(e.getValue()))
                ));
    }

    /**
     * Возвращает общую статистику по всем обогатителям.
     */
    public OverallStatistics getOverallStatistics() {
        List<EnrichmentMetrics> allMetrics = metricsStore.values().stream()
                .flatMap(Queue::stream)
                .collect(Collectors.toList());

        if (allMetrics.isEmpty()) {
            return OverallStatistics.empty();
        }

        long totalExecutions = allMetrics.size();
        long successCount = allMetrics.stream().filter(EnrichmentMetrics::isSuccess).count();
        long errorCount = totalExecutions - successCount;

        double avgQualityScore = allMetrics.stream()
                .mapToDouble(EnrichmentMetrics::getQualityScore)
                .average()
                .orElse(0);

        double avgExecutionTime = allMetrics.stream()
                .filter(m -> m.getExecutionTime() != null)
                .mapToDouble(m -> m.getExecutionTime().toMillis())
                .average()
                .orElse(0);

        int totalInputLength = allMetrics.stream()
                .mapToInt(EnrichmentMetrics::getInputLength)
                .sum();

        int totalOutputLength = allMetrics.stream()
                .mapToInt(EnrichmentMetrics::getOutputLength)
                .sum();

        return OverallStatistics.builder()
                .totalExecutions(totalExecutions)
                .successCount(successCount)
                .errorCount(errorCount)
                .successRate((double) successCount / totalExecutions * 100)
                .averageQualityScore(avgQualityScore)
                .averageExecutionTimeMs(avgExecutionTime)
                .totalInputLength(totalInputLength)
                .totalOutputLength(totalOutputLength)
                .totalAddedLength(totalOutputLength - totalInputLength)
                .enricherCount(metricsStore.size())
                .build();
    }

    /**
     * Возвращает топ обогатителей по качеству.
     */
    public List<Map.Entry<String, Double>> getTopEnrichersByQuality(int limit) {
        return getAllStatistics().entrySet().stream()
                .sorted((e1, e2) -> Double.compare(
                        e2.getValue().getAverageQualityScore(),
                        e1.getValue().getAverageQualityScore()))
                .limit(limit)
                .map(e -> Map.entry(e.getKey(), e.getValue().getAverageQualityScore()))
                .collect(Collectors.toList());
    }

    /**
     * Возвращает обогатители с проблемами (низкое качество или ошибки).
     */
    public List<EnricherHealthIssue> getEnrichersWithIssues() {
        List<EnricherHealthIssue> issues = new ArrayList<>();

        for (Map.Entry<String, EnricherStatistics> entry : getAllStatistics().entrySet()) {
            String name = entry.getKey();
            EnricherStatistics stats = entry.getValue();

            // Проверка на низкий success rate
            if (stats.getSuccessRate() < 90) {
                issues.add(new EnricherHealthIssue(
                        name,
                        "LOW_SUCCESS_RATE",
                        String.format("Success rate is %.1f%% (below 90%%)", stats.getSuccessRate()),
                        stats.getAverageQualityScore()
                ));
            }

            // Проверка на высокое время выполнения
            if (stats.getAverageExecutionTimeMs() > 1000) {
                issues.add(new EnricherHealthIssue(
                        name,
                        "HIGH_LATENCY",
                        String.format("Average execution time is %.0fms (above 1000ms)", stats.getAverageExecutionTimeMs()),
                        stats.getAverageQualityScore()
                ));
            }

            // Проверка на низкое качество
            if (stats.getAverageQualityScore() < 50) {
                issues.add(new EnricherHealthIssue(
                        name,
                        "LOW_QUALITY",
                        String.format("Average quality score is %.1f (below 50)", stats.getAverageQualityScore()),
                        stats.getAverageQualityScore()
                ));
            }
        }

        return issues;
    }

    /**
     * Очищает старые метрики.
     */
    public void cleanup() {
        Instant cutoff = Instant.now().minus(Duration.ofHours(24));

        metricsStore.forEach((name, queue) -> {
            while (!queue.isEmpty() && queue.peek() != null && 
                   queue.peek().getTimestamp() != null && 
                   queue.peek().getTimestamp().isBefore(cutoff)) {
                queue.poll();
            }
        });

        lastCleanup = Instant.now();
        log.debug("Cleaned up metrics older than {}", cutoff);
    }

    /**
     * Полностью очищает все метрики.
     */
    public void clear() {
        metricsStore.clear();
        lastCleanup = Instant.now();
        log.info("Cleared all enrichment metrics");
    }

    private EnricherStatistics calculateStatistics(String enricherName, List<EnrichmentMetrics> metrics) {
        if (metrics.isEmpty()) {
            return EnricherStatistics.empty(enricherName);
        }

        long totalExecutions = metrics.size();
        long successCount = metrics.stream().filter(EnrichmentMetrics::isSuccess).count();
        long errorCount = totalExecutions - successCount;

        double avgQualityScore = metrics.stream()
                .mapToDouble(EnrichmentMetrics::getQualityScore)
                .average()
                .orElse(0);

        double avgExecutionTime = metrics.stream()
                .filter(m -> m.getExecutionTime() != null)
                .mapToDouble(m -> m.getExecutionTime().toMillis())
                .average()
                .orElse(0);

        double avgInputLength = metrics.stream()
                .mapToInt(EnrichmentMetrics::getInputLength)
                .average()
                .orElse(0);

        double avgOutputLength = metrics.stream()
                .mapToInt(EnrichmentMetrics::getOutputLength)
                .average()
                .orElse(0);

        double avgGrowthPercentage = metrics.stream()
                .filter(EnrichmentMetrics::isSuccess)
                .mapToDouble(EnrichmentMetrics::getGrowthPercentage)
                .average()
                .orElse(0);

        // Перцентили времени выполнения
        List<Long> executionTimes = metrics.stream()
                .filter(m -> m.getExecutionTime() != null)
                .map(m -> m.getExecutionTime().toMillis())
                .sorted()
                .collect(Collectors.toList());

        long p50ExecutionTime = getPercentile(executionTimes, 50);
        long p95ExecutionTime = getPercentile(executionTimes, 95);
        long p99ExecutionTime = getPercentile(executionTimes, 99);

        // Последняя ошибка
        Optional<EnrichmentMetrics> lastError = metrics.stream()
                .filter(m -> !m.isSuccess())
                .max(Comparator.comparing(EnrichmentMetrics::getTimestamp));

        return EnricherStatistics.builder()
                .enricherName(enricherName)
                .totalExecutions(totalExecutions)
                .successCount(successCount)
                .errorCount(errorCount)
                .successRate((double) successCount / totalExecutions * 100)
                .averageQualityScore(avgQualityScore)
                .averageExecutionTimeMs(avgExecutionTime)
                .p50ExecutionTimeMs(p50ExecutionTime)
                .p95ExecutionTimeMs(p95ExecutionTime)
                .p99ExecutionTimeMs(p99ExecutionTime)
                .averageInputLength(avgInputLength)
                .averageOutputLength(avgOutputLength)
                .averageGrowthPercentage(avgGrowthPercentage)
                .lastError(lastError.map(EnrichmentMetrics::getErrorMessage).orElse(null))
                .lastErrorTime(lastError.map(EnrichmentMetrics::getTimestamp).orElse(null))
                .build();
    }

    private long getPercentile(List<Long> sortedValues, int percentile) {
        if (sortedValues.isEmpty()) return 0;
        int index = (int) Math.ceil(percentile / 100.0 * sortedValues.size()) - 1;
        return sortedValues.get(Math.max(0, Math.min(index, sortedValues.size() - 1)));
    }

    /**
     * Статистика по отдельному обогатителю.
     */
    @lombok.Builder
    @lombok.Data
    public static class EnricherStatistics {
        private String enricherName;
        private long totalExecutions;
        private long successCount;
        private long errorCount;
        private double successRate;
        private double averageQualityScore;
        private double averageExecutionTimeMs;
        private long p50ExecutionTimeMs;
        private long p95ExecutionTimeMs;
        private long p99ExecutionTimeMs;
        private double averageInputLength;
        private double averageOutputLength;
        private double averageGrowthPercentage;
        private String lastError;
        private Instant lastErrorTime;

        public static EnricherStatistics empty(String enricherName) {
            return EnricherStatistics.builder()
                    .enricherName(enricherName)
                    .totalExecutions(0)
                    .successCount(0)
                    .errorCount(0)
                    .successRate(0)
                    .averageQualityScore(0)
                    .averageExecutionTimeMs(0)
                    .build();
        }
    }

    /**
     * Общая статистика по всем обогатителям.
     */
    @lombok.Builder
    @lombok.Data
    public static class OverallStatistics {
        private long totalExecutions;
        private long successCount;
        private long errorCount;
        private double successRate;
        private double averageQualityScore;
        private double averageExecutionTimeMs;
        private int totalInputLength;
        private int totalOutputLength;
        private int totalAddedLength;
        private int enricherCount;

        public static OverallStatistics empty() {
            return OverallStatistics.builder()
                    .totalExecutions(0)
                    .successCount(0)
                    .errorCount(0)
                    .successRate(0)
                    .averageQualityScore(0)
                    .averageExecutionTimeMs(0)
                    .enricherCount(0)
                    .build();
        }
    }

    /**
     * Проблема со здоровьем обогатителя.
     */
    @lombok.AllArgsConstructor
    @lombok.Data
    public static class EnricherHealthIssue {
        private String enricherName;
        private String issueType;
        private String description;
        private double qualityScore;
    }
}