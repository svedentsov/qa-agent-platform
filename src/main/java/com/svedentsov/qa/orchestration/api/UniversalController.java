package com.svedentsov.qa.orchestration.api;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.UniversalFacade;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
import com.svedentsov.qa.shared.task.TaskSubmissionResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Описывает вложенный компонент Universal Controller, используемый в контуре HTTP API agent runtime.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/orchestrator")
@RequiredArgsConstructor
@Tag(name = "Универсальный ИИ-оркестратор", description = "Единый интерфейс для поиска по базе знаний, чата и агентов")
public class UniversalController {

    private static final String E2E_INVALID_SSE_EVENT_TRIGGER = "E2E020_INVALID_SSE_EVENT";
    private static final String E2E_ASK_STREAM_HTTP_500_TRIGGER = "E2E092_ASK_STREAM_HTTP_500";
    private static final String E2E_ASK_STREAM_INVALID_CONTENT_TYPE_TRIGGER = "E2E093_ASK_STREAM_INVALID_CONTENT_TYPE";
    private static final String E2E_STREAM_ABORT_AFTER_CONTENT_TRIGGER = "E2E094_STREAM_ABORT_AFTER_CONTENT";
    private static final ServerSentEvent<String> E2E_MALFORMED_SSE_EVENT =
            ServerSentEvent.<String>builder("{\"type\":\"malformed_event\"").build();

    private final UniversalFacade universalFacade;
    private final ObjectMapper objectMapper;

    @PostMapping("/ask")
    @Operation(summary = "Универсальный асинхронный запрос (Запрос-Ответ)")
    @ApiResponse(responseCode = "202", description = "Задача принята")
    public Mono<ResponseEntity<TaskSubmissionResponse>> ask(@Valid @RequestBody UniversalRequest request) {
        return universalFacade.processAsync(request)
                .map(response -> new ResponseEntity<>(response, HttpStatus.ACCEPTED));
    }

    @PostMapping(value = "/ask-stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "Универсальный потоковый запрос через поток событий")
    public Mono<ResponseEntity<?>> askStream(@Valid @RequestBody UniversalRequest request) {
        if (hasQueryMarker(request, E2E_ASK_STREAM_HTTP_500_TRIGGER)) {
            return Mono.just(ResponseEntity
                    .status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("message", "E2E092 controlled ask-stream HTTP 500")));
        }
        if (hasQueryMarker(request, E2E_ASK_STREAM_INVALID_CONTENT_TYPE_TRIGGER)) {
            return Mono.just(ResponseEntity
                    .ok()
                    .contentType(MediaType.TEXT_PLAIN)
                    .body("E2E093 controlled non-SSE response"));
        }
        return Mono.just(ResponseEntity
                .ok()
                .contentType(MediaType.TEXT_EVENT_STREAM)
                .body(askStreamEvents(request)));
    }

    private Flux<ServerSentEvent<String>> askStreamEvents(UniversalRequest request) {
        if (hasQueryMarker(request, E2E_STREAM_ABORT_AFTER_CONTENT_TRIGGER)) {
            return Flux.just(
                    toServerSentEvent(new UniversalResponse.StatusUpdate("E2E094 stream abort probe started")),
                    toServerSentEvent(new UniversalResponse.Content("E2E094 partial content before controlled stream abort.")),
                    toServerSentEvent(new UniversalResponse.Error("E2E094 controlled stream abort after partial content")),
                    toServerSentEvent(new UniversalResponse.Done("E2E094 stream abort probe completed."))
            );
        }
        AtomicBoolean invalidEventInserted = new AtomicBoolean(false);
        return universalFacade.processStream(request)
                .concatMap(response -> {
                    ServerSentEvent<String> event = toServerSentEvent(response);
                    if (isE2eInvalidSseEventProbe(request) && invalidEventInserted.compareAndSet(false, true)) {
                        return Flux.just(event, E2E_MALFORMED_SSE_EVENT);
                    }
                    return Flux.just(event);
                });
    }

    private ServerSentEvent<String> toServerSentEvent(UniversalResponse response) {
        try {
            return ServerSentEvent.<String>builder(objectMapper.writerFor(UniversalResponse.class).writeValueAsString(response)).build();
        } catch (JsonProcessingException error) {
            log.warn("Не удалось сериализовать SSE-событие: {}", error.getMessage(), error);
            return ServerSentEvent.<String>builder("{\"type\":\"error\",\"message\":\"Ошибка сериализации события потока.\"}").build();
        }
    }

    private boolean isE2eInvalidSseEventProbe(UniversalRequest request) {
        return hasQueryMarker(request, E2E_INVALID_SSE_EVENT_TRIGGER);
    }

    private boolean hasQueryMarker(UniversalRequest request, String marker) {
        return request != null
                && request.query() != null
                && request.query().contains(marker);
    }
}
