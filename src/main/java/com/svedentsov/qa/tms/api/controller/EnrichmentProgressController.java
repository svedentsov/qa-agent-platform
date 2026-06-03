package com.svedentsov.qa.tms.api.controller;

import com.svedentsov.qa.tms.application.service.EnrichmentProgressService;
import com.svedentsov.qa.tms.application.service.EnrichmentProgressService.EnrichmentProgressEvent;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * REST контроллер для отслеживания прогресса обогащения тест-кейсов.
 * Предоставляет SSE endpoint для real-time обновлений.
 */
@Slf4j
@RestController
@RequestMapping("/api/tms/enrichment")
@RequiredArgsConstructor
@Tag(name = "Enrichment Progress", description = "API для отслеживания прогресса обогащения тест-кейсов")
public class EnrichmentProgressController {

    private final EnrichmentProgressService progressService;

    /**
     * SSE поток для отслеживания прогресса обогащения.
     *
     * @param projectId ID проекта (опционально, для фильтрации по проекту)
     * @param sessionId ID сессии (опционально, для фильтрации по сессии)
     * @return SSE поток событий прогресса
     */
    @GetMapping(value = "/progress/stream", produces = "text/event-stream")
    @Operation(summary = "SSE поток прогресса обогащения",
            description = "Server-Sent Events поток для real-time обновлений прогресса обогащения тест-кейсов")
    public Flux<ServerSentEvent<EnrichmentProgressEvent>> streamEnrichmentProgress(
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) String sessionId) {

        log.debug("SSE subscription request: projectId={}, sessionId={}", projectId, sessionId);

        Flux<EnrichmentProgressEvent> eventFlux;

        if (sessionId != null && !sessionId.isBlank()) {
            eventFlux = progressService.subscribeToSessionEvents(sessionId);
        } else if (projectId != null) {
            eventFlux = progressService.subscribeToProjectEvents(projectId);
        } else {
            eventFlux = progressService.subscribeToEvents();
        }

        // Начальное событие для немедленного подтверждения подключения
        String connectedSessionId = sessionId != null && !sessionId.isBlank()
                ? sessionId
                : "connected-" + UUID.randomUUID();

        ServerSentEvent<EnrichmentProgressEvent> connectedEvent = ServerSentEvent.<EnrichmentProgressEvent>builder()
                .event("connected")
                .comment("SSE connection established")
                .data(new EnrichmentProgressEvent(
                        connectedSessionId,
                        projectId,
                        null,
                        0,
                        0,
                        0,
                        null, // testCaseProgress - для connected не применимо
                        "CONNECTED",
                        "SSE connection established",
                        null,
                        OffsetDateTime.now()
                ))
                .build();

        // Create heartbeat flux to keep connection alive (every 15 seconds для более быстрого обнаружения разрыва)
        Flux<ServerSentEvent<EnrichmentProgressEvent>> heartbeatFlux = Flux.interval(Duration.ofSeconds(15))
                .map(seq -> ServerSentEvent.<EnrichmentProgressEvent>builder()
                        .event("heartbeat")
                        .comment("keep-alive heartbeat " + seq)
                        .build());

        // Merge events with heartbeat
        Flux<ServerSentEvent<EnrichmentProgressEvent>> eventsFlux = eventFlux
                .map(event -> ServerSentEvent.<EnrichmentProgressEvent>builder()
                        .event(event.status())
                        .id(event.sessionId() + "-" + event.timestamp().toInstant().toEpochMilli())
                        .data(event)
                        .build());

        // Начинаем с события connected, затем объединяем с остальными событиями
        return Flux.concat(
                        Flux.just(connectedEvent),
                        eventsFlux.mergeWith(heartbeatFlux)
                ).doOnCancel(() -> log.debug("SSE client disconnected: projectId={}, sessionId={}", projectId, sessionId))
                .doOnError(e -> log.error("SSE error: {}", e.getMessage()));
    }

    /**
     * Проверяет статус сессии обогащения.
     *
     * @param sessionId ID сессии
     * @return информация о сессии
     */
    @GetMapping("/progress/session/{sessionId}")
    @Operation(summary = "Получить статус сессии обогащения",
            description = "Возвращает информацию об активной сессии обогащения")
    public SessionStatusResponse getSessionStatus(@PathVariable String sessionId) {
        EnrichmentProgressService.EnrichmentSession session = progressService.getSession(sessionId);
        if (session == null) {
            return new SessionStatusResponse(sessionId, false, 0, 0, 0, 0, null);
        }

        int total = session.getTestCaseIds().size();
        int completed = session.getCompletedCount();
        int failed = session.getFailedCount();
        int progress = total > 0 ? (int) (((completed + failed) * 100.0) / total) : 0;

        return new SessionStatusResponse(
                sessionId,
                true,
                total,
                completed,
                failed,
                progress,
                session.getStartedAt()
        );
    }

    /**
     * Ответ со статусом сессии.
     */
    public record SessionStatusResponse(
            String sessionId,
            boolean active,
            int totalCount,
            int completedCount,
            int failedCount,
            int progress,
            Object startedAt
    ) {
    }
}
