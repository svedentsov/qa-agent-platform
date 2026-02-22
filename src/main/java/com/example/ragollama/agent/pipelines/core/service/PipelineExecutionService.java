package com.example.ragollama.agent.pipelines.core.service;

import com.example.ragollama.agent.history.AgentExecutionHistoryService;
import com.example.ragollama.agent.pipelines.core.domain.PipelineExecution;
import com.example.ragollama.agent.pipelines.core.domain.PipelineExecutionEvent;
import com.example.ragollama.agent.pipelines.core.repository.PipelineExecutionRepository;
import com.example.ragollama.agent.pipelines.core.repository.PipelineExecutionRepository.PipelineStats;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

/**
 * Сервис для работы с историей запусков пайплайнов.
 * Интегрирован с системой событий для real-time обновлений.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PipelineExecutionService {

    private final PipelineExecutionRepository repository;
    private final PipelineEventService eventService;
    private final AgentExecutionHistoryService historyService;

    /**
     * Создать новую запись о запуске пайплайна.
     */
    public Mono<PipelineExecution> startExecution(String pipelineName, String triggeredBy, 
                                                   java.util.Map<String, Object> inputArguments) {
        PipelineExecution execution = PipelineExecution.builder()
                .pipelineName(pipelineName)
                .status(PipelineExecution.Status.RUNNING)
                .triggeredBy(triggeredBy)
                .inputArguments(inputArguments)
                .startedAt(Instant.now())
                .build();

        return repository.save(execution)
                .doOnNext(e -> log.info("Started pipeline execution: {} ({})", pipelineName, e.getId()));
    }

    /**
     * Завершить выполнение пайплайна успешно.
     */
    public Mono<PipelineExecution> completeExecution(UUID executionId, 
                                                      java.util.Map<String, Object> outputResult,
                                                      java.util.List<PipelineExecution.StageResult> stageResults) {
        return repository.findById(executionId)
                .flatMap(execution -> {
                    Instant now = Instant.now();
                    execution.setStatus(PipelineExecution.Status.COMPLETED);
                    execution.setOutputResult(outputResult);
                    execution.setStageResults(stageResults);
                    execution.setCompletedAt(now);
                    execution.setDurationMs(ChronoUnit.MILLIS.between(execution.getStartedAt(), now));

                    return repository.save(execution)
                            .doOnNext(e -> log.info("Completed pipeline execution: {} ({}ms)", 
                                    e.getPipelineName(), e.getDurationMs()));
                });
    }

    /**
     * Завершить выполнение пайплайна с ошибкой.
     */
    public Mono<PipelineExecution> failExecution(UUID executionId, String errorMessage) {
        return repository.findById(executionId)
                .flatMap(execution -> {
                    Instant now = Instant.now();
                    execution.setStatus(PipelineExecution.Status.FAILED);
                    execution.setErrorMessage(errorMessage);
                    execution.setCompletedAt(now);
                    execution.setDurationMs(ChronoUnit.MILLIS.between(execution.getStartedAt(), now));

                    return repository.save(execution)
                            .doOnNext(e -> log.error("Failed pipeline execution: {} - {}", 
                                    e.getPipelineName(), errorMessage));
                });
    }

    /**
     * Получить историю запусков пайплайна.
     */
    public Flux<PipelineExecution> getExecutionHistory(String pipelineName, int page, int size) {
        return repository.findByPipelineNameOrderByStartedAtDesc(pipelineName, PageRequest.of(page, size));
    }

    /**
     * Получить последние запуски всех пайплайнов.
     */
    public Flux<PipelineExecution> getRecentExecutions(int limit) {
        return repository.findRecentExecutions(limit);
    }

    /**
     * Получить детали запуска.
     */
    public Mono<PipelineExecution> getExecution(UUID executionId) {
        return repository.findById(executionId);
    }

    /**
     * Получить статистику по пайплайну.
     */
    public Mono<PipelineStats> getPipelineStats(String pipelineName) {
        return repository.getStatsByPipelineName(pipelineName);
    }

    /**
     * Получить запуски за период.
     */
    public Flux<PipelineExecution> getExecutionsBetween(Instant start, Instant end, int limit) {
        return repository.findByStartedAtBetweenOrderByStartedAtDesc(start, end, PageRequest.of(0, limit));
    }

    /**
     * Получить запуски по статусу.
     */
    public Flux<PipelineExecution> getExecutionsByStatus(PipelineExecution.Status status, int limit) {
        return repository.findByStatusOrderByStartedAtDesc(status, PageRequest.of(0, limit));
    }
    
    // ==================== Методы с интеграцией событий ====================
    
    /**
     * Создать новую запись о запуске пайплайна с публикацией события.
     */
    public Mono<PipelineExecution> startExecutionWithEvents(String pipelineName, String triggeredBy, 
                                                             Map<String, Object> inputArguments) {
        return startExecution(pipelineName, triggeredBy, inputArguments)
                .doOnNext(execution -> 
                        eventService.publishStarted(execution.getId(), pipelineName));
    }
    
    /**
     * Завершить выполнение пайплайна успешно с публикацией события.
     */
    public Mono<PipelineExecution> completeExecutionWithEvents(UUID executionId, 
                                                                Map<String, Object> outputResult,
                                                                java.util.List<PipelineExecution.StageResult> stageResults) {
        return completeExecution(executionId, outputResult, stageResults)
                .doOnNext(execution -> 
                        eventService.publishCompleted(execution.getId(), execution.getPipelineName(), outputResult));
    }
    
    /**
     * Завершить выполнение пайплайна с ошибкой с публикацией события.
     */
    public Mono<PipelineExecution> failExecutionWithEvents(UUID executionId, String errorMessage) {
        return failExecution(executionId, errorMessage)
                .doOnNext(execution -> 
                        eventService.publishFailed(execution.getId(), execution.getPipelineName(), errorMessage));
    }
    
    /**
     * Отменить выполнение пайплайна.
     */
    public Mono<PipelineExecution> cancelExecution(UUID executionId) {
        return repository.findById(executionId)
                .filter(exec -> exec.getStatus() == PipelineExecution.Status.RUNNING)
                .flatMap(execution -> {
                    Instant now = Instant.now();
                    execution.setStatus(PipelineExecution.Status.CANCELLED);
                    execution.setCompletedAt(now);
                    execution.setDurationMs(ChronoUnit.MILLIS.between(execution.getStartedAt(), now));
                    execution.setErrorMessage("Cancelled by user");

                    return repository.save(execution)
                            .flatMap(saved -> 
                                    historyService.cancelRunningSteps(executionId)
                                            .thenReturn(saved))
                            .doOnNext(saved -> 
                                    eventService.publishCancelled(saved.getId(), saved.getPipelineName()))
                            .doOnNext(saved -> log.info("Cancelled pipeline execution: {} ({})", 
                                    saved.getPipelineName(), saved.getId()));
                });
    }
    
    /**
     * Опубликовать событие этапа.
     */
    public void publishStageEvent(UUID executionId, String pipelineName, 
                                   int stage, int totalStages, String stageName,
                                   Map<String, Object> data) {
        eventService.publishStageCompleted(executionId, pipelineName, stage, totalStages, stageName, data);
    }
    
    /**
     * Опубликовать событие ожидания утверждения.
     */
    public void publishWaitingApprovalEvent(UUID executionId, String pipelineName, 
                                             UUID approvalId, UUID testCaseId) {
        eventService.publishWaitingApproval(executionId, pipelineName, approvalId, testCaseId);
    }
    
    /**
     * Получить запуски для проекта.
     */
    public Flux<PipelineExecution> getExecutionsForProject(UUID projectId, int limit) {
        return repository.findAll()
                .filter(exec -> {
                    Object projectData = exec.getInputArguments().get("projectId");
                    return projectData != null && projectData.equals(projectId);
                })
                .take(limit);
    }
    
    /**
     * Получить активные запуски.
     */
    public Flux<PipelineExecution> getActiveExecutions() {
        return repository.findByStatusOrderByStartedAtDesc(PipelineExecution.Status.RUNNING, 
                PageRequest.of(0, 100));
    }
}
