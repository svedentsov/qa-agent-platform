package com.svedentsov.qa.agent.dashboard.domain;

import com.svedentsov.qa.agent.dashboard.model.AgentExecutionEvent;
import com.svedentsov.qa.agent.dashboard.model.AgentMetricsSummary;
import com.svedentsov.qa.agent.dashboard.model.CostMetricsDto;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Сервис для сбора и агрегации метрик агентов.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AgentMetricsService {

    @Value("${app.finops.quotas.costs.input:0.001}")
    private double inputCostPer1k;

    @Value("${app.finops.quotas.costs.output:0.003}")
    private double outputCostPer1k;

    // In-memory хранилище активных выполнений (для real-time мониторинга)
    private final Map<String, AgentExecutionEvent> activeExecutions = new ConcurrentHashMap<>();

    // In-memory хранилище последних событий (для WebSocket)
    private final List<AgentExecutionEvent> recentEvents = Collections.synchronizedList(new LinkedList<>());

    /**
     * Регистрация начала выполнения агента
     */
    public AgentExecutionEvent registerExecutionStart(String agentId, String agentName,
                                                      String agentLevel, String modelName,
                                                      String requestId, String sessionId) {
        AgentExecutionEvent event = AgentExecutionEvent.builder()
                .eventId(UUID.randomUUID().toString())
                .agentId(agentId)
                .agentName(agentName)
                .agentLevel(agentLevel)
                .modelName(modelName)
                .requestId(requestId)
                .sessionId(sessionId)
                .status(AgentExecutionEvent.ExecutionStatus.STARTED)
                .startedAt(Instant.now())
                .progressPercent(0)
                .build();

        activeExecutions.put(agentId + ":" + requestId, event);
        addRecentEvent(event);

        log.info("Agent execution started: {} - {}", agentName, event.getEventId());
        return event;
    }

    /**
     * Обновление прогресса выполнения
     */
    public void updateProgress(String agentId, String requestId, int progressPercent, String currentStep) {
        String key = agentId + ":" + requestId;
        AgentExecutionEvent event = activeExecutions.get(key);
        if (event != null) {
            event.setProgressPercent(progressPercent);
            event.setCurrentStep(currentStep);
            event.setStatus(AgentExecutionEvent.ExecutionStatus.RUNNING);
        }
    }

    /**
     * Регистрация завершения выполнения агента
     */
    public AgentExecutionEvent registerExecutionComplete(String agentId, String requestId,
                                                         int inputTokens, int outputTokens,
                                                         long durationMs, boolean success,
                                                         String errorMessage) {
        String key = agentId + ":" + requestId;
        AgentExecutionEvent event = activeExecutions.remove(key);

        if (event == null) {
            log.warn("No active execution found for key: {}", key);
            return null;
        }

        int totalTokens = inputTokens + outputTokens;
        double cost = calculateCost(inputTokens, outputTokens);

        event.setStatus(success ? AgentExecutionEvent.ExecutionStatus.COMPLETED
                : AgentExecutionEvent.ExecutionStatus.FAILED);
        event.setCompletedAt(Instant.now());
        event.setDurationMs(durationMs);
        event.setInputTokens(inputTokens);
        event.setOutputTokens(outputTokens);
        event.setTotalTokens(totalTokens);
        event.setCostUsd(cost);
        event.setErrorMessage(errorMessage);
        event.setProgressPercent(100);

        addRecentEvent(event);

        log.info("Agent execution completed: {} - status: {}, tokens: {}, cost: ${}",
                event.getAgentName(), event.getStatus(), totalTokens, cost);

        return event;
    }

    /**
     * Получение агрегированной сводки метрик
     */
    public Mono<AgentMetricsSummary> getMetricsSummary(Instant start, Instant end, String granularity) {
        return Mono.fromCallable(() -> {
            List<AgentExecutionEvent> events = getEventsInRange(start, end);

            // Группировка по агентам
            Map<String, List<AgentExecutionEvent>> byAgent = events.stream()
                    .collect(Collectors.groupingBy(AgentExecutionEvent::getAgentId));

            List<AgentMetricsSummary.AgentMetricItem> agentMetrics = byAgent.entrySet().stream()
                    .map(e -> buildAgentMetricItem(e.getKey(), e.getValue()))
                    .collect(Collectors.toList());

            // Группировка по моделям
            Map<String, List<AgentExecutionEvent>> byModel = events.stream()
                    .filter(e -> e.getModelName() != null)
                    .collect(Collectors.groupingBy(AgentExecutionEvent::getModelName));

            Map<String, AgentMetricsSummary.ModelMetrics> modelMetrics = byModel.entrySet().stream()
                    .collect(Collectors.toMap(
                            Map.Entry::getKey,
                            e -> buildModelMetrics(e.getKey(), e.getValue())
                    ));

            // Подсчет общих метрик
            long totalExecutions = events.size();
            long successful = events.stream()
                    .filter(e -> e.getStatus() == AgentExecutionEvent.ExecutionStatus.COMPLETED)
                    .count();
            long failed = events.stream()
                    .filter(e -> e.getStatus() == AgentExecutionEvent.ExecutionStatus.FAILED)
                    .count();

            long totalTokens = events.stream()
                    .filter(Objects::nonNull)
                    .mapToLong(e -> e.getTotalTokens() != null ? e.getTotalTokens() : 0)
                    .sum();

            double totalCost = events.stream()
                    .filter(Objects::nonNull)
                    .mapToDouble(e -> e.getCostUsd() != null ? e.getCostUsd() : 0.0)
                    .sum();

            long totalDuration = events.stream()
                    .filter(Objects::nonNull)
                    .mapToLong(e -> e.getDurationMs() != null ? e.getDurationMs() : 0)
                    .sum();

            // Активные агенты
            int activeAgents = (int) events.stream()
                    .filter(e -> e.getStatus() == AgentExecutionEvent.ExecutionStatus.RUNNING)
                    .map(AgentExecutionEvent::getAgentId)
                    .distinct()
                    .count();

            return AgentMetricsSummary.builder()
                    .totalAgents(byAgent.size())
                    .activeAgents(activeAgents)
                    .runningAgents(activeAgents)
                    .queuedAgents(0)
                    .totalExecutions(totalExecutions)
                    .successfulExecutions(successful)
                    .failedExecutions(failed)
                    .successRate(totalExecutions > 0 ? (double) successful / totalExecutions * 100 : 0)
                    .totalDurationMs(totalDuration)
                    .avgDurationMs(totalExecutions > 0 ? (double) totalDuration / totalExecutions : 0)
                    .totalTokens(totalTokens)
                    .totalCostUsd(totalCost)
                    .agentMetrics(agentMetrics)
                    .modelMetrics(modelMetrics)
                    .timeRange(AgentMetricsSummary.TimeRange.builder()
                            .start(start)
                            .end(end)
                            .granularity(granularity)
                            .build())
                    .generatedAt(Instant.now())
                    .build();
        });
    }

    /**
     * Получение метрик стоимости
     */
    public Mono<CostMetricsDto> getCostMetrics(Instant start, Instant end) {
        return Mono.fromCallable(() -> {
            List<AgentExecutionEvent> events = getEventsInRange(start, end);

            long inputTokens = events.stream()
                    .filter(Objects::nonNull)
                    .mapToLong(e -> e.getInputTokens() != null ? e.getInputTokens() : 0)
                    .sum();

            long outputTokens = events.stream()
                    .filter(Objects::nonNull)
                    .mapToLong(e -> e.getOutputTokens() != null ? e.getOutputTokens() : 0)
                    .sum();

            long totalTokens = inputTokens + outputTokens;
            double totalCost = events.stream()
                    .filter(Objects::nonNull)
                    .mapToDouble(e -> e.getCostUsd() != null ? e.getCostUsd() : 0.0)
                    .sum();

            // Группировка по агентам
            Map<String, List<AgentExecutionEvent>> byAgent = events.stream()
                    .filter(Objects::nonNull)
                    .collect(Collectors.groupingBy(e -> e.getAgentId() + ":" + e.getAgentName()));

            List<CostMetricsDto.AgentCostBreakdown> costByAgent = byAgent.entrySet().stream()
                    .map(e -> {
                        String[] parts = e.getKey().split(":");
                        List<AgentExecutionEvent> agentEvents = e.getValue();
                        double agentCost = agentEvents.stream()
                                .mapToDouble(ev -> ev.getCostUsd() != null ? ev.getCostUsd() : 0.0)
                                .sum();
                        long agentTokens = agentEvents.stream()
                                .mapToLong(ev -> ev.getTotalTokens() != null ? ev.getTotalTokens() : 0)
                                .sum();

                        return CostMetricsDto.AgentCostBreakdown.builder()
                                .agentId(parts[0])
                                .agentName(parts.length > 1 ? parts[1] : parts[0])
                                .costUsd(agentCost)
                                .tokens(agentTokens)
                                .executionCount(agentEvents.size())
                                .percentage(totalCost > 0 ? agentCost / totalCost * 100 : 0)
                                .build();
                    })
                    .sorted((a, b) -> Double.compare(b.getCostUsd(), a.getCostUsd()))
                    .collect(Collectors.toList());

            // Группировка по моделям
            Map<String, Double> costByModel = events.stream()
                    .filter(Objects::nonNull)
                    .filter(e -> e.getModelName() != null)
                    .collect(Collectors.groupingBy(
                            AgentExecutionEvent::getModelName,
                            Collectors.summingDouble(e -> e.getCostUsd() != null ? e.getCostUsd() : 0.0)
                    ));

            // Daily costs
            Map<java.time.LocalDate, List<AgentExecutionEvent>> byDay = events.stream()
                    .filter(Objects::nonNull)
                    .filter(e -> e.getStartedAt() != null)
                    .collect(Collectors.groupingBy(e -> e.getStartedAt().atZone(java.time.ZoneId.systemDefault()).toLocalDate()));

            List<CostMetricsDto.DailyCost> dailyCosts = byDay.entrySet().stream()
                    .map(e -> CostMetricsDto.DailyCost.builder()
                            .date(e.getKey().atStartOfDay(java.time.ZoneId.systemDefault()).toInstant())
                            .costUsd(e.getValue().stream().mapToDouble(ev -> ev.getCostUsd() != null ? ev.getCostUsd() : 0.0).sum())
                            .tokens(e.getValue().stream().mapToLong(ev -> ev.getTotalTokens() != null ? ev.getTotalTokens() : 0).sum())
                            .executions(e.getValue().size())
                            .build())
                    .sorted(Comparator.comparing(CostMetricsDto.DailyCost::getDate))
                    .collect(Collectors.toList());

            return CostMetricsDto.builder()
                    .totalCostUsd(totalCost)
                    .totalTokens(totalTokens)
                    .inputTokens(inputTokens)
                    .outputTokens(outputTokens)
                    .inputCostPer1k(inputCostPer1k)
                    .outputCostPer1k(outputCostPer1k)
                    .executionCount(events.size())
                    .avgCostPerExecution(events.isEmpty() ? 0 : totalCost / events.size())
                    .costByAgent(costByAgent)
                    .costByModel(costByModel)
                    .dailyCosts(dailyCosts)
                    .periodStart(start)
                    .periodEnd(end)
                    .build();
        });
    }

    /**
     * Получение активных выполнений
     */
    public List<AgentExecutionEvent> getActiveExecutions() {
        return new ArrayList<>(activeExecutions.values());
    }

    /**
     * Получение потока событий (для WebSocket)
     */
    public Flux<AgentExecutionEvent> getEventsStream(Duration window) {
        Instant cutoff = Instant.now().minus(window);
        return Flux.fromIterable(recentEvents.stream()
                .filter(e -> e.getStartedAt().isAfter(cutoff))
                .collect(Collectors.toList()));
    }

    /**
     * Получение событий за период
     */
    private List<AgentExecutionEvent> getEventsInRange(Instant start, Instant end) {
        return recentEvents.stream()
                .filter(e -> e.getStartedAt() != null)
                .filter(e -> !e.getStartedAt().isBefore(start) && !e.getStartedAt().isAfter(end))
                .collect(Collectors.toList());
    }

    /**
     * Добавление события в недавние
     */
    private void addRecentEvent(AgentExecutionEvent event) {
        recentEvents.add(event);
        // Ограничиваем размер списка
        while (recentEvents.size() > 10000) {
            recentEvents.remove(0);
        }
    }

    /**
     * Расчет стоимости
     */
    private double calculateCost(int inputTokens, int outputTokens) {
        return (inputTokens / 1000.0) * inputCostPer1k +
                (outputTokens / 1000.0) * outputCostPer1k;
    }

    /**
     * Построение метрик агента
     */
    private AgentMetricsSummary.AgentMetricItem buildAgentMetricItem(String agentId,
                                                                     List<AgentExecutionEvent> events) {
        long successCount = events.stream()
                .filter(e -> e.getStatus() == AgentExecutionEvent.ExecutionStatus.COMPLETED)
                .count();

        return AgentMetricsSummary.AgentMetricItem.builder()
                .agentId(agentId)
                .agentName(events.get(0).getAgentName())
                .agentLevel(events.get(0).getAgentLevel())
                .executionCount(events.size())
                .successRate(events.isEmpty() ? 0 : (double) successCount / events.size() * 100)
                .avgDurationMs(events.stream()
                        .mapToLong(e -> e.getDurationMs() != null ? e.getDurationMs() : 0)
                        .average()
                        .orElse(0))
                .totalTokens(events.stream()
                        .mapToLong(e -> e.getTotalTokens() != null ? e.getTotalTokens() : 0)
                        .sum())
                .totalCostUsd(events.stream()
                        .mapToDouble(e -> e.getCostUsd() != null ? e.getCostUsd() : 0.0)
                        .sum())
                .lastStatus(events.get(0).getStatus())
                .lastExecutedAt(events.stream()
                        .map(AgentExecutionEvent::getStartedAt)
                        .filter(Objects::nonNull)
                        .max(Comparator.naturalOrder())
                        .orElse(null))
                .build();
    }

    /**
     * Построение метрик модели
     */
    private AgentMetricsSummary.ModelMetrics buildModelMetrics(String modelName,
                                                               List<AgentExecutionEvent> events) {
        long totalTokens = events.stream()
                .mapToLong(e -> e.getTotalTokens() != null ? e.getTotalTokens() : 0)
                .sum();
        double totalCost = events.stream()
                .mapToDouble(e -> e.getCostUsd() != null ? e.getCostUsd() : 0.0)
                .sum();

        return AgentMetricsSummary.ModelMetrics.builder()
                .modelName(modelName)
                .executionCount(events.size())
                .successfulExecutions(events.stream()
                        .filter(e -> e.getStatus() == AgentExecutionEvent.ExecutionStatus.COMPLETED)
                        .count())
                .successRate(events.isEmpty() ? 0 : (double) events.stream()
                        .filter(e -> e.getStatus() == AgentExecutionEvent.ExecutionStatus.COMPLETED)
                        .count() / events.size() * 100)
                .avgDurationMs(events.stream()
                        .mapToLong(e -> e.getDurationMs() != null ? e.getDurationMs() : 0)
                        .average()
                        .orElse(0))
                .totalTokens(totalTokens)
                .totalCostUsd(totalCost)
                .costPer1kTokens(totalTokens > 0 ? (totalCost / totalTokens) * 1000 : 0)
                .build();
    }
}
