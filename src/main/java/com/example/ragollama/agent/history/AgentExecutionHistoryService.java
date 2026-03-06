package com.example.ragollama.agent.history;

import com.example.ragollama.agent.AgentResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Сервис для управления историей запусков агентов.
 * Обеспечивает запись, поиск и анализ метрик выполнения.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AgentExecutionHistoryService {

    private final AgentExecutionHistoryRepository repository;

    /**
     * Начать запись выполнения агента.
     */
    public Mono<AgentExecutionHistory> startExecution(String agentName, Map<String, Object> inputPayload, 
                                                       String pipelineName, UUID executionId) {
        AgentExecutionHistory history = AgentExecutionHistory.builder()
                .agentName(agentName)
                .pipelineName(pipelineName)
                .executionId(executionId)
                .status(AgentExecutionHistory.Status.RUNNING)
                .inputPayload(inputPayload != null ? new HashMap<>(inputPayload) : new HashMap<>())
                .startedAt(OffsetDateTime.now())
                .build();

        return repository.save(history)
                .doOnNext(saved -> log.debug("Started execution tracking: {} ({})", agentName, saved.getId()));
    }

    /**
     * Завершить выполнение агента с результатом.
     */
    public Mono<AgentExecutionHistory> completeExecution(UUID historyId, AgentResult result) {
        return repository.findById(historyId)
                .flatMap(history -> {
                    history.setStatus(result.status() == AgentResult.Status.SUCCESS 
                            ? AgentExecutionHistory.Status.SUCCESS 
                            : AgentExecutionHistory.Status.FAILURE);
                    history.setSummary(result.summary());
                    history.setOutputResult(result.details());
                    history.setCompletedAt(OffsetDateTime.now());
                    
                    if (history.getStartedAt() != null && history.getCompletedAt() != null) {
                        long durationMs = java.time.Duration.between(
                                history.getStartedAt(), history.getCompletedAt()).toMillis();
                        history.setDurationMs(durationMs);
                    }

                    return repository.save(history);
                })
                .doOnNext(saved -> log.debug("Completed execution: {} ({}) in {}ms", 
                        saved.getAgentName(), saved.getStatus(), saved.getDurationMs()));
    }

    /**
     * Записать ошибку выполнения.
     */
    public Mono<AgentExecutionHistory> failExecution(UUID historyId, String errorMessage) {
        return repository.findById(historyId)
                .flatMap(history -> {
                    history.setStatus(AgentExecutionHistory.Status.FAILURE);
                    history.setErrorMessage(errorMessage);
                    history.setCompletedAt(OffsetDateTime.now());
                    
                    if (history.getStartedAt() != null && history.getCompletedAt() != null) {
                        long durationMs = java.time.Duration.between(
                                history.getStartedAt(), history.getCompletedAt()).toMillis();
                        history.setDurationMs(durationMs);
                    }

                    return repository.save(history);
                })
                .doOnError(e -> log.error("Failed to mark execution as failed: {}", e.getMessage()));
    }

    /**
     * Получить последние запуски с пагинацией.
     */
    public Flux<AgentExecutionHistory> getRecentExecutions(int page, int size) {
        Pageable pageable = PageRequest.of(page, size);
        return repository.findAllByOrderByStartedAtDesc(pageable);
    }

    /**
     * Получить историю запусков конкретного агента.
     */
    public Flux<AgentExecutionHistory> getAgentHistory(String agentName, int limit) {
        Pageable pageable = PageRequest.of(0, limit);
        return repository.findByAgentNameOrderByStartedAtDesc(agentName, pageable);
    }

    /**
     * Получить статистику по агенту.
     */
    public Mono<AgentExecutionStats> getAgentStats(String agentName) {
        return Mono.zip(
                repository.countByAgentName(agentName),
                repository.getStatusStatsByAgentName(agentName).collectList(),
                repository.getAverageDurationByAgentName(agentName).defaultIfEmpty(0.0)
        ).map(tuple -> {
            long totalRuns = tuple.getT1();
            List<AgentExecutionHistoryRepository.AgentExecutionStatusStats> statusStats = tuple.getT2();
            double avgDuration = tuple.getT3();

            long successCount = statusStats.stream()
                    .filter(s -> s.getStatus() != null && s.getStatus() == AgentExecutionHistory.Status.SUCCESS)
                    .mapToLong(s -> s.getCount() != null ? s.getCount() : 0L)
                    .findFirst()
                    .orElse(0L);

            long failureCount = statusStats.stream()
                    .filter(s -> s.getStatus() != null && s.getStatus() == AgentExecutionHistory.Status.FAILURE)
                    .mapToLong(s -> s.getCount() != null ? s.getCount() : 0L)
                    .findFirst()
                    .orElse(0L);

            return new AgentExecutionStats(
                    agentName,
                    totalRuns,
                    successCount,
                    failureCount,
                    totalRuns > 0 ? (double) successCount / totalRuns * 100 : 0.0,
                    avgDuration
            );
        });
    }

    /**
     * Получить запуски за период.
     */
    public Flux<AgentExecutionHistory> getExecutionsBetween(OffsetDateTime start, OffsetDateTime end, int limit) {
        Pageable pageable = PageRequest.of(0, limit);
        return repository.findByStartedAtBetweenOrderByStartedAtDesc(start, end, pageable);
    }

    /**
     * Получить запуски в рамках одного выполнения пайплайна.
     */
    public Flux<AgentExecutionHistory> getPipelineExecutionSteps(UUID executionId) {
        return repository.findByExecutionIdOrderByStartedAtAsc(executionId);
    }

    /**
     * Поиск запусков по имени агента.
     */
    public Flux<AgentExecutionHistory> searchByAgentName(String query, int limit) {
        Pageable pageable = PageRequest.of(0, limit);
        return repository.findByAgentNameContainingIgnoreCaseOrderByStartedAtDesc(query, pageable);
    }

    /**
     * Получить последние запуски агента.
     */
    public Flux<AgentExecutionHistory> getLastRuns(String agentName, int count) {
        Pageable pageable = PageRequest.of(0, count);
        return repository.findByAgentNameOrderByStartedAtDesc(agentName, pageable);
    }

    /**
     * Получить запись по ID.
     */
    public Mono<AgentExecutionHistory> getById(UUID id) {
        return repository.findById(id);
    }

    /**
     * Удалить старые записи (очистка истории).
     */
    public Mono<Void> deleteOlderThan(OffsetDateTime cutoffDate) {
        log.info("Deleting execution history older than {}", cutoffDate);
        // Используем кастомный запрос для удаления старых записей
        return repository.findAll()
                .filter(h -> h.getCreatedAt() != null && h.getCreatedAt().isBefore(cutoffDate))
                .flatMap(repository::delete)
                .then();
    }

    /**
     * Записать результат агента в один шаг (для синхронного выполнения).
     */
    public Mono<AgentExecutionHistory> recordExecution(String agentName, 
                                                        Map<String, Object> inputPayload,
                                                        AgentResult result,
                                                        String pipelineName) {
        OffsetDateTime now = OffsetDateTime.now();
        AgentExecutionHistory history = AgentExecutionHistory.builder()
                .agentName(agentName)
                .pipelineName(pipelineName)
                .status(result.status() == AgentResult.Status.SUCCESS 
                        ? AgentExecutionHistory.Status.SUCCESS 
                        : AgentExecutionHistory.Status.FAILURE)
                .inputPayload(inputPayload != null ? new HashMap<>(inputPayload) : new HashMap<>())
                .outputResult(result.details())
                .summary(result.summary())
                .startedAt(now)
                .completedAt(now)
                .durationMs(0L)
                .build();

        return repository.save(history);
    }
    
    // ==================== Новые методы для тест-кейсов ====================
    
    /**
     * Получить историю запусков для конкретного тест-кейса.
     */
    public Flux<AgentExecutionHistory> getTestCaseHistory(UUID testCaseId) {
        return repository.findByTestCaseIdOrderByStartedAtDesc(testCaseId)
                .doOnNext(h -> log.debug("Found history for test case {}: {}", testCaseId, h.getId()));
    }
    
    /**
     * Получить историю запусков для проекта.
     */
    public Flux<AgentExecutionHistory> getProjectHistory(UUID projectId) {
        return repository.findByProjectIdOrderByStartedAtDesc(projectId)
                .doOnNext(h -> log.debug("Found history for project {}: {}", projectId, h.getId()));
    }
    
    /**
     * Получить историю запусков для проекта с пагинацией.
     */
    public Flux<AgentExecutionHistory> getProjectHistory(UUID projectId, int page, int size) {
        Pageable pageable = PageRequest.of(page, size);
        return repository.findByProjectIdOrderByStartedAtDesc(projectId, pageable);
    }
    
    /**
     * Получить статистику по проекту.
     */
    public Mono<ProjectExecutionStats> getProjectStats(UUID projectId) {
        return Mono.zip(
                repository.countByProjectId(projectId),
                repository.getStatusStatsByProjectId(projectId).collectList(),
                repository.getAverageDurationByProjectId(projectId).defaultIfEmpty(0.0)
        ).map(tuple -> {
            long totalRuns = tuple.getT1();
            List<AgentExecutionHistoryRepository.AgentExecutionStatusStats> statusStats = tuple.getT2();
            double avgDuration = tuple.getT3();

            long successCount = statusStats.stream()
                    .filter(s -> s.getStatus() != null && s.getStatus() == AgentExecutionHistory.Status.SUCCESS)
                    .mapToLong(s -> s.getCount() != null ? s.getCount() : 0L)
                    .findFirst()
                    .orElse(0L);

            long failureCount = statusStats.stream()
                    .filter(s -> s.getStatus() != null && s.getStatus() == AgentExecutionHistory.Status.FAILURE)
                    .mapToLong(s -> s.getCount() != null ? s.getCount() : 0L)
                    .findFirst()
                    .orElse(0L);

            return new ProjectExecutionStats(
                    projectId,
                    totalRuns,
                    successCount,
                    failureCount,
                    totalRuns > 0 ? (double) successCount / totalRuns * 100 : 0.0,
                    avgDuration
            );
        });
    }
    
    /**
     * Начать запись выполнения агента для тест-кейса.
     */
    public Mono<AgentExecutionHistory> startExecutionForTestCase(
            String agentName, 
            Map<String, Object> inputPayload, 
            String pipelineName, 
            UUID executionId,
            UUID testCaseId,
            UUID projectId) {
        
        AgentExecutionHistory history = AgentExecutionHistory.builder()
                .agentName(agentName)
                .pipelineName(pipelineName)
                .executionId(executionId)
                .testCaseId(testCaseId)
                .projectId(projectId)
                .status(AgentExecutionHistory.Status.RUNNING)
                .inputPayload(inputPayload != null ? new HashMap<>(inputPayload) : new HashMap<>())
                .startedAt(OffsetDateTime.now())
                .build();

        return repository.save(history)
                .doOnNext(saved -> log.debug("Started execution tracking for test case {}: {} ({})", 
                        testCaseId, agentName, saved.getId()));
    }
    
    /**
     * Записать результат агента для тест-кейса в один шаг.
     */
    public Mono<AgentExecutionHistory> recordExecutionForTestCase(
            String agentName, 
            Map<String, Object> inputPayload,
            AgentResult result,
            String pipelineName,
            UUID testCaseId,
            UUID projectId) {
        
        OffsetDateTime now = OffsetDateTime.now();
        AgentExecutionHistory history = AgentExecutionHistory.builder()
                .agentName(agentName)
                .pipelineName(pipelineName)
                .testCaseId(testCaseId)
                .projectId(projectId)
                .status(result.status() == AgentResult.Status.SUCCESS 
                        ? AgentExecutionHistory.Status.SUCCESS 
                        : AgentExecutionHistory.Status.FAILURE)
                .inputPayload(inputPayload != null ? new HashMap<>(inputPayload) : new HashMap<>())
                .outputResult(result.details())
                .summary(result.summary())
                .startedAt(now)
                .completedAt(now)
                .durationMs(0L)
                .build();

        return repository.save(history);
    }
    
    /**
     * Отменить все running выполнения для пайплайна.
     */
    public Mono<Void> cancelRunningSteps(UUID executionId) {
        return repository.findByExecutionIdOrderByStartedAtAsc(executionId)
                .filter(h -> h.getStatus() == AgentExecutionHistory.Status.RUNNING)
                .flatMap(h -> {
                    h.setStatus(AgentExecutionHistory.Status.FAILURE);
                    h.setCompletedAt(OffsetDateTime.now());
                    h.setErrorMessage("Cancelled by user");
                    return repository.save(h);
                })
                .then()
                .doOnSuccess(v -> log.info("Cancelled running steps for execution: {}", executionId));
    }
    
    /**
     * Статистика выполнения для проекта.
     */
    public record ProjectExecutionStats(
            UUID projectId,
            long totalRuns,
            long successCount,
            long failureCount,
            double successRate,
            double avgDurationMs
    ) {}
}
