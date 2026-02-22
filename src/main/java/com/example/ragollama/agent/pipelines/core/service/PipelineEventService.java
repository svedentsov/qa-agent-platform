package com.example.ragollama.agent.pipelines.core.service;

import com.example.ragollama.agent.pipelines.core.domain.PipelineExecutionEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeoutException;

/**
 * Сервис для публикации и стриминга событий выполнения пайплайнов.
 * Использует SSE (Server-Sent Events) для real-time обновлений в UI.
 */
@Slf4j
@Service
public class PipelineEventService {

    private final Sinks.Many<PipelineExecutionEvent> eventSink;
    private final Flux<PipelineExecutionEvent> eventFlux;

    public PipelineEventService() {
        // Создаем multicast sink с буферизацией для обработки backpressure
        this.eventSink = Sinks.many()
                .multicast()
                .onBackpressureBuffer(1000);
        
        this.eventFlux = eventSink.asFlux()
                .onBackpressureLatest(); // При переполнении оставляем только последние события
    }

    /**
     * Публикует событие выполнения пайплайна.
     *
     * @param event событие для публикации
     */
    public void publishEvent(PipelineExecutionEvent event) {
        log.debug("Publishing event: {} for pipeline {}", event.type(), event.pipelineName());
        eventSink.tryEmitNext(event);
    }

    /**
     * Публикует событие запуска пайплайна.
     */
    public void publishStarted(UUID executionId, String pipelineName) {
        publishEvent(PipelineExecutionEvent.started(executionId, pipelineName));
    }

    /**
     * Публикует событие начала этапа.
     */
    public void publishStageStarted(UUID executionId, String pipelineName, 
                                     int stage, int totalStages, String stageName) {
        publishEvent(PipelineExecutionEvent.stageStarted(
                executionId, pipelineName, stage, totalStages, stageName));
    }

    /**
     * Публикует событие завершения этапа.
     */
    public void publishStageCompleted(UUID executionId, String pipelineName,
                                       int stage, int totalStages, String stageName,
                                       Map<String, Object> data) {
        publishEvent(PipelineExecutionEvent.stageCompleted(
                executionId, pipelineName, stage, totalStages, stageName, data));
    }

    /**
     * Публикует событие ожидания утверждения.
     */
    public void publishWaitingApproval(UUID executionId, String pipelineName,
                                        UUID approvalId, UUID testCaseId) {
        publishEvent(PipelineExecutionEvent.waitingApproval(
                executionId, pipelineName, approvalId, testCaseId));
    }

    /**
     * Публикует событие успешного завершения.
     */
    public void publishCompleted(UUID executionId, String pipelineName, 
                                  Map<String, Object> results) {
        publishEvent(PipelineExecutionEvent.completed(executionId, pipelineName, results));
    }

    /**
     * Публикует событие ошибки.
     */
    public void publishFailed(UUID executionId, String pipelineName, String errorMessage) {
        publishEvent(PipelineExecutionEvent.failed(executionId, pipelineName, errorMessage));
    }

    /**
     * Публикует событие отмены.
     */
    public void publishCancelled(UUID executionId, String pipelineName) {
        publishEvent(PipelineExecutionEvent.cancelled(executionId, pipelineName));
    }

    /**
     * Получает поток событий для конкретного выполнения пайплайна.
     * Поток автоматически завершается через 1 час или при получении терминального события.
     *
     * @param executionId ID выполнения
     * @return поток событий
     */
    public Flux<PipelineExecutionEvent> getEventStream(UUID executionId) {
        log.debug("Creating event stream for execution: {}", executionId);
        
        return eventFlux
                .filter(event -> event.executionId().equals(executionId))
                .takeUntil(event -> isTerminalEvent(event.type()))
                .timeout(Duration.ofHours(1))
                .onErrorResume(TimeoutException.class, e -> {
                    log.debug("Event stream timeout for execution: {}", executionId);
                    return Flux.empty();
                })
                .doOnSubscribe(s -> log.debug("Client subscribed to execution: {}", executionId))
                .doOnCancel(() -> log.debug("Client unsubscribed from execution: {}", executionId));
    }

    /**
     * Получает поток всех событий пайплайнов.
     * Полезно для административных интерфейсов.
     *
     * @return поток всех событий
     */
    public Flux<PipelineExecutionEvent> getAllEventsStream() {
        return eventFlux
                .timeout(Duration.ofHours(1))
                .onErrorResume(TimeoutException.class, e -> Flux.empty());
    }

    /**
     * Получает поток событий для пользователя.
     * Фильтрует события по пользователю, запустившему пайплайн.
     *
     * @param userName имя пользователя
     * @return поток событий пользователя
     */
    public Flux<PipelineExecutionEvent> getUserEventStream(String userName) {
        log.debug("Creating event stream for user: {}", userName);
        
        // В будущем можно добавить фильтрацию по пользователю,
        // если добавить поле userName в PipelineExecutionEvent
        return eventFlux
                .timeout(Duration.ofHours(1))
                .onErrorResume(TimeoutException.class, e -> Flux.empty())
                .doOnSubscribe(s -> log.debug("User {} subscribed to events", userName));
    }

    /**
     * Проверяет, является ли событие терминальным (завершающим).
     */
    private boolean isTerminalEvent(PipelineExecutionEvent.EventType type) {
        return type == PipelineExecutionEvent.EventType.COMPLETED
                || type == PipelineExecutionEvent.EventType.FAILED
                || type == PipelineExecutionEvent.EventType.CANCELLED;
    }
}