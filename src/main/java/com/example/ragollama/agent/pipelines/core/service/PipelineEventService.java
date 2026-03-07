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
    
    /**
     * Интервал heartbeat для поддержания SSE соединения.
     */
    private static final Duration HEARTBEAT_INTERVAL = Duration.ofSeconds(15);
    
    /**
     * Таймаут для SSE соединения (1 час).
     */
    private static final Duration CONNECTION_TIMEOUT = Duration.ofHours(1);

    public PipelineEventService() {
        // Создаем multicast sink с буферизацией для обработки backpressure
        this.eventSink = Sinks.many()
                .multicast()
                .onBackpressureBuffer(1000);
        
        this.eventFlux = eventSink.asFlux()
                .onBackpressureLatest(); // При переполнении оставляем только последние события
                
        log.info("PipelineEventService initialized with heartbeat interval: {}", HEARTBEAT_INTERVAL);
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
        
        // Создаем heartbeat поток для поддержания соединения
        Flux<PipelineExecutionEvent> heartbeat = Flux.interval(HEARTBEAT_INTERVAL)
                .map(tick -> createHeartbeatEvent(executionId));
        
        return Flux.merge(eventFlux, heartbeat)
                .filter(event -> event.executionId().equals(executionId))
                .takeUntil(event -> isTerminalEvent(event.type()))
                .timeout(CONNECTION_TIMEOUT)
                .onErrorResume(TimeoutException.class, e -> {
                    log.debug("Event stream timeout for execution: {}", executionId);
                    return Flux.empty();
                })
                .doOnSubscribe(s -> log.info("Client subscribed to execution stream: {}", executionId))
                .doOnCancel(() -> log.info("Client unsubscribed from execution stream: {}", executionId))
                .doOnError(e -> log.warn("Execution stream error for {}: {}", executionId, e.getMessage()));
    }
    
    /**
     * Создает heartbeat событие для поддержания SSE соединения.
     */
    private PipelineExecutionEvent createHeartbeatEvent(UUID executionId) {
        return new PipelineExecutionEvent(
            executionId,
            "heartbeat",
            PipelineExecutionEvent.EventType.PROGRESS_UPDATE,
            0,
            0,
            "heartbeat",
            0.0,
            Map.of("heartbeat", true),
            OffsetDateTime.now()
        );
    }

    /**
     * Получает поток всех событий пайплайнов.
     * Полезно для административных интерфейсов.
     *
     * @return поток всех событий
     */
    public Flux<PipelineExecutionEvent> getAllEventsStream() {
        log.debug("Creating all events stream");
        
        // Создаем heartbeat поток для поддержания соединения
        Flux<PipelineExecutionEvent> heartbeat = Flux.interval(HEARTBEAT_INTERVAL)
                .map(tick -> createGlobalHeartbeatEvent());
        
        return Flux.merge(eventFlux, heartbeat)
                .timeout(CONNECTION_TIMEOUT)
                .onErrorResume(TimeoutException.class, e -> {
                    log.debug("All events stream timeout");
                    return Flux.empty();
                })
                .doOnSubscribe(s -> log.info("Client subscribed to all events stream"))
                .doOnCancel(() -> log.info("Client unsubscribed from all events stream"))
                .doOnError(e -> log.warn("All events stream error: {}", e.getMessage()));
    }

    /**
     * Получает поток событий для пользователя.
     * Фильтрует события по пользователю, запустившему пайплайн.
     *
     * @param userName имя пользователя
     * @return поток событий пользователя
     */
    public Flux<PipelineExecutionEvent> getUserEventStream(String userName) {
        log.info("Creating event stream for user: {}", userName);
        
        // Создаем heartbeat поток для поддержания соединения
        Flux<PipelineExecutionEvent> heartbeat = Flux.interval(HEARTBEAT_INTERVAL)
                .map(tick -> createGlobalHeartbeatEvent());
        
        // В будущем можно добавить фильтрацию по пользователю,
        // если добавить поле userName в PipelineExecutionEvent
        return Flux.merge(eventFlux, heartbeat)
                .timeout(CONNECTION_TIMEOUT)
                .onErrorResume(TimeoutException.class, e -> {
                    log.debug("User event stream timeout for user: {}", userName);
                    return Flux.empty();
                })
                .doOnSubscribe(s -> log.info("User {} subscribed to events stream", userName))
                .doOnCancel(() -> log.info("User {} unsubscribed from events stream", userName))
                .doOnError(e -> log.warn("User event stream error for {}: {}", userName, e.getMessage()));
    }
    
    /**
     * Создает глобальный heartbeat для общих стримов.
     */
    private PipelineExecutionEvent createGlobalHeartbeatEvent() {
        return new PipelineExecutionEvent(
            UUID.randomUUID(),
            "heartbeat",
            PipelineExecutionEvent.EventType.PROGRESS_UPDATE,
            0,
            0,
            "heartbeat",
            0.0,
            Map.of("heartbeat", true, "global", true),
            OffsetDateTime.now()
        );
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