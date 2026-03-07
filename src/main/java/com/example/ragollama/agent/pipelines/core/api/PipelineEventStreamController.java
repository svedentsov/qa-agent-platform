package com.example.ragollama.agent.pipelines.core.api;

import com.example.ragollama.agent.pipelines.core.domain.PipelineExecutionEvent;
import com.example.ragollama.agent.pipelines.core.service.PipelineEventService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;

import java.util.UUID;

/**
 * REST контроллер для SSE (Server-Sent Events) стриминга событий пайплайнов.
 * Позволяет клиентам подписываться на real-time обновления о выполнении пайплайнов.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/pipelines")
@RequiredArgsConstructor
@Tag(name = "Pipeline Events", description = "SSE API для real-time событий пайплайнов")
public class PipelineEventStreamController {

    private final PipelineEventService eventService;

    /**
     * SSE поток событий конкретного выполнения пайплайна.
     * Клиент подписывается и получает события в реальном времени.
     * Поток автоматически завершается при завершении пайплайна (COMPLETED, FAILED, CANCELLED)
     * или через 1 час неактивности.
     *
     * @param executionId ID выполнения пайплайна
     * @return поток событий выполнения
     */
    @GetMapping(value = "/executions/{executionId}/stream", 
                produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "SSE поток событий выполнения пайплайна",
               description = "Возвращает real-time события о прогрессе выполнения пайплайна")
    public Flux<PipelineExecutionEvent> streamExecutionEvents(
            @Parameter(description = "ID выполнения пайплайна")
            @PathVariable UUID executionId) {
        
        log.info("Client subscribed to execution stream: {}", executionId);
        
        return eventService.getEventStream(executionId)
                .doOnNext(event -> log.debug("SSE event sent: {} for execution {}", 
                        event.type(), executionId))
                .doOnComplete(() -> log.info("Execution stream completed: {}", executionId))
                .doOnError(e -> log.error("Execution stream error: {} - {}", 
                        executionId, e.getMessage()));
    }

    /**
     * SSE поток всех событий пайплайнов пользователя.
     * Полезно для отображения уведомлений о всех запущенных пайплайнах.
     * 
     * Примечание: EventSource не поддерживает заголовки, поэтому userName можно передать
     * через query parameter или заголовок.
     *
     * @param userName имя пользователя (из заголовка или query parameter)
     * @return поток всех событий пайплайнов
     */
    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "SSE поток всех событий пайплайнов",
               description = "Возвращает все события пайплайнов пользователя в реальном времени. " +
                            "EventSource не поддерживает заголовки, используйте query parameter ?userName=xxx")
    public Flux<PipelineExecutionEvent> streamUserEvents(
            @Parameter(description = "Имя пользователя (можно передать через query parameter)") 
            @RequestParam(value = "userName", required = false) String userNameParam,
            @Parameter(hidden = true) 
            @RequestHeader(value = "X-User-Name", required = false) String userNameHeader) {
        
        // Приоритет: query parameter > header > default
        String userName = userNameParam != null ? userNameParam : 
                          userNameHeader != null ? userNameHeader : "system";
        
        log.info("User '{}' subscribed to all pipeline events stream", userName);
        
        return eventService.getUserEventStream(userName)
                .doOnNext(event -> log.debug("SSE user event sent: {} to user {}", 
                        event.type(), userName))
                .doOnCancel(() -> log.info("User '{}' unsubscribed from events stream", userName))
                .doOnError(e -> log.error("User event stream error for '{}': {}", 
                        userName, e.getMessage()));
    }

    /**
     * SSE поток событий для проекта.
     * Фильтрует события по проекту.
     *
     * @param projectId ID проекта
     * @return поток событий проекта
     */
    @GetMapping(value = "/projects/{projectId}/stream", 
                produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "SSE поток событий пайплайнов проекта",
               description = "Возвращает события пайплайнов конкретного проекта")
    public Flux<PipelineExecutionEvent> streamProjectEvents(
            @Parameter(description = "ID проекта")
            @PathVariable UUID projectId) {
        
        log.info("Client subscribed to project events: {}", projectId);
        
        // Фильтруем события по projectId в data
        return eventService.getAllEventsStream()
                .filter(event -> {
                    Object projectData = event.data().get("projectId");
                    return projectData != null && projectData.equals(projectId);
                })
                .doOnCancel(() -> log.info("Client unsubscribed from project: {}", projectId));
    }
}