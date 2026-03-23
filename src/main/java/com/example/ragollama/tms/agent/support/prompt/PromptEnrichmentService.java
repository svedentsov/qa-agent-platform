package com.example.ragollama.tms.agent.support.prompt;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Сервис для обогащения промптов с использованием паттерна Chain of Responsibility.
 * <p>
 * Обогащает базовые промпты дополнительными данными:
 * - Контекст проекта/пользователя
 * - RAG данные
 * - История взаимодействия
 * - Ограничения/правила
 * - Примеры
 * <p>
 * Включает сбор метрик качества обогащения для мониторинга и оптимизации.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PromptEnrichmentService {

    private final List<PromptEnricher> enrichers = new CopyOnWriteArrayList<>();
    private final EnrichmentMetricsCollector metricsCollector;

    /**
     * Регистрирует обогатитель в цепочке.
     */
    public void registerEnricher(PromptEnricher enricher) {
        if (enricher != null) {
            enrichers.add(enricher);
            enrichers.sort(Comparator.comparingInt(PromptEnricher::getPriority));
            log.info("Registered prompt enricher: {} with priority {}",
                    enricher.getClass().getSimpleName(), enricher.getPriority());
        }
    }

    /**
     * Инициализация после создания бина.
     */
    @PostConstruct
    public void init() {
        log.info("PromptEnrichmentService initialized with {} enrichers", enrichers.size());
    }

    /**
     * Обогащает базовый промпт, последовательно применяя все зарегистрированные обогатители.
     * Полностью реактивная реализация без блокировок.
     *
     * @param basePrompt базовый промпт
     * @param context    контекст обогащения
     * @return обогащенный промпт в Mono
     */
    public Mono<String> enrichReactive(String basePrompt, EnrichmentContext context) {
        if (basePrompt == null || basePrompt.isBlank()) {
            log.warn("Empty base prompt provided, skipping enrichment");
            return Mono.justOrEmpty(basePrompt);
        }

        if (context == null) {
            log.debug("No enrichment context provided, returning base prompt");
            return Mono.just(basePrompt);
        }

        // Начинаем с базового промпта и последовательно применяем enrichers
        Mono<String> result = Mono.just(basePrompt);

        for (PromptEnricher enricher : enrichers) {
            if (enricher.canEnrich(context)) {
                result = result.flatMap(prompt -> applyEnricher(prompt, context, enricher));
            }
        }

        return result;
    }

    /**
     * Применяет один enricher к промпту с метриками.
     */
    private Mono<String> applyEnricher(String prompt, EnrichmentContext context, PromptEnricher enricher) {
        String enricherName = enricher.getClass().getSimpleName();
        Instant start = Instant.now();
        int inputLength = prompt.length();

        return enricher.enrich(prompt, context)
                .map(enriched -> {
                    Duration executionTime = Duration.between(start, Instant.now());

                    if (enriched != null && !enriched.equals(prompt)) {
                        int addedChars = enriched.length() - prompt.length();
                        log.debug("Enriched prompt with {}: +{} chars in {}ms", enricherName, addedChars, executionTime.toMillis());

                        Map<String, Object> additionalMetrics = new HashMap<>();
                        additionalMetrics.put("addedChars", addedChars);
                        additionalMetrics.put("enricherType", enricherName);

                        metricsCollector.recordSuccess(
                                enricherName,
                                inputLength,
                                enriched.length(),
                                executionTime,
                                additionalMetrics
                        );
                    }
                    return enriched;
                })
                .onErrorResume(e -> {
                    Duration executionTime = Duration.between(start, Instant.now());
                    log.error("Error enriching with {}: {}", enricherName, e.getMessage());
                    metricsCollector.recordError(enricherName, e.getMessage(), executionTime);
                    // Возвращаем исходный промпт при ошибке
                    return Mono.just(prompt);
                })
                .switchIfEmpty(Mono.just(prompt));
    }

    /**
     * Асинхронная версия обогащения промпта с метриками.
     * Алиас для enrichReactive для удобства.
     *
     * @param basePrompt базовый промпт
     * @param context    контекст обогащения
     * @return обогащенный промпт в Mono
     */
    public Mono<String> enrichAsync(String basePrompt, EnrichmentContext context) {
        return enrichReactive(basePrompt, context);
    }

    /**
     * Асинхронная версия с детальными метриками.
     * Полностью реактивная реализация.
     *
     * @param basePrompt базовый промпт
     * @param context    контекст обогащения
     * @return EnrichmentResult с промптом и метриками
     */
    public Mono<EnrichmentResult> enrichWithMetrics(String basePrompt, EnrichmentContext context) {
        if (basePrompt == null || basePrompt.isBlank()) {
            return Mono.just(EnrichmentResult.empty(basePrompt));
        }

        if (context == null) {
            return Mono.just(EnrichmentResult.empty(basePrompt));
        }

        Instant totalStart = Instant.now();
        Map<String, EnrichmentMetrics> enricherMetrics = new HashMap<>();

        // Используем аккумулятор для сбора метрик
        Mono<String> result = Mono.just(basePrompt);

        for (PromptEnricher enricher : enrichers) {
            if (enricher.canEnrich(context)) {
                result = result.flatMap(prompt ->
                        applyEnricherWithMetrics(prompt, context, enricher, enricherMetrics));
            }
        }

        return result.map(enriched -> {
            Duration totalTime = Duration.between(totalStart, Instant.now());
            double overallQualityScore = calculateOverallQualityScore(enricherMetrics);

            return EnrichmentResult.builder()
                    .originalPrompt(basePrompt)
                    .enrichedPrompt(enriched)
                    .enricherMetrics(new HashMap<>(enricherMetrics))
                    .totalEnrichmentTime(totalTime)
                    .overallQualityScore(overallQualityScore)
                    .enrichersApplied(enricherMetrics.size())
                    .build();
        });
    }

    /**
     * Применяет enricher с записью метрик в Map.
     */
    private Mono<String> applyEnricherWithMetrics(
            String prompt,
            EnrichmentContext context,
            PromptEnricher enricher,
            Map<String, EnrichmentMetrics> enricherMetrics) {

        String enricherName = enricher.getClass().getSimpleName();
        Instant start = Instant.now();
        int inputLength = prompt.length();

        return enricher.enrich(prompt, context)
                .map(enriched -> {
                    Duration executionTime = Duration.between(start, Instant.now());

                    if (enriched != null && !enriched.equals(prompt)) {
                        int addedChars = enriched.length() - prompt.length();
                        Map<String, Object> additionalMetrics = new HashMap<>();
                        additionalMetrics.put("addedChars", addedChars);
                        additionalMetrics.put("enricherType", enricherName);

                        EnrichmentMetrics metrics = EnrichmentMetrics.success(
                                enricherName, inputLength, enriched.length(),
                                executionTime, additionalMetrics);
                        enricherMetrics.put(enricherName, metrics);
                        metricsCollector.record(metrics);
                    }
                    return enriched;
                })
                .onErrorResume(e -> {
                    Duration executionTime = Duration.between(start, Instant.now());
                    EnrichmentMetrics metrics = EnrichmentMetrics.error(
                            enricherName, e.getMessage(), executionTime);
                    enricherMetrics.put(enricherName, metrics);
                    metricsCollector.record(metrics);
                    return Mono.just(prompt);
                })
                .switchIfEmpty(Mono.just(prompt));
    }

    /**
     * Проверяет, доступно ли обогащение.
     */
    public boolean isEnrichmentAvailable() {
        return !enrichers.isEmpty();
    }

    /**
     * Возвращает количество зарегистрированных обогатителей.
     */
    public int getEnricherCount() {
        return enrichers.size();
    }

    /**
     * Возвращает коллектор метрик для прямого доступа.
     */
    public EnrichmentMetricsCollector getMetricsCollector() {
        return metricsCollector;
    }

    /**
     * Возвращает статистику по всем обогатителям.
     */
    public Map<String, EnrichmentMetricsCollector.EnricherStatistics> getEnricherStatistics() {
        return metricsCollector.getAllStatistics();
    }

    /**
     * Возвращает общую статистику.
     */
    public EnrichmentMetricsCollector.OverallStatistics getOverallStatistics() {
        return metricsCollector.getOverallStatistics();
    }

    /**
     * Возвращает обогатители с проблемами.
     */
    public List<EnrichmentMetricsCollector.EnricherHealthIssue> getEnrichersWithIssues() {
        return metricsCollector.getEnrichersWithIssues();
    }

    private double calculateOverallQualityScore(Map<String, EnrichmentMetrics> metrics) {
        if (metrics.isEmpty()) return 0;
        return metrics.values().stream()
                .mapToDouble(EnrichmentMetrics::getQualityScore)
                .average()
                .orElse(0);
    }

    /**
     * Результат обогащения с метриками.
     */
    @lombok.Builder
    @lombok.Data
    public static class EnrichmentResult {
        private String originalPrompt;
        private String enrichedPrompt;
        private Map<String, EnrichmentMetrics> enricherMetrics;
        private Duration totalEnrichmentTime;
        private double overallQualityScore;
        private int enrichersApplied;

        public static EnrichmentResult empty(String prompt) {
            return EnrichmentResult.builder()
                    .originalPrompt(prompt)
                    .enrichedPrompt(prompt)
                    .enricherMetrics(new HashMap<>())
                    .totalEnrichmentTime(Duration.ZERO)
                    .overallQualityScore(0)
                    .enrichersApplied(0)
                    .build();
        }

        public int getAddedLength() {
            if (originalPrompt == null || enrichedPrompt == null) return 0;
            return enrichedPrompt.length() - originalPrompt.length();
        }

        public double getGrowthPercentage() {
            if (originalPrompt == null || originalPrompt.isEmpty()) return 0;
            return ((double) getAddedLength() / originalPrompt.length()) * 100;
        }
    }
}