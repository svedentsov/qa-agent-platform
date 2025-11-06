package com.example.ragollama.chat.api;

import com.example.ragollama.chat.api.dto.ChatRequest;
import com.example.ragollama.orchestration.OrchestrationService;
import com.example.ragollama.orchestration.dto.UniversalResponse;
import com.example.ragollama.shared.task.TaskSubmissionResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Контроллер для управления простыми чат-взаимодействиями.
 * Полностью адаптирован под неблокирующую модель Spring WebFlux.
 */
@RestController
@RequestMapping("/api/v1/chat")
@RequiredArgsConstructor
@Tag(name = "Chat Controller", description = "API для простого чата (без RAG)")
public class ChatController {

    private final OrchestrationService orchestrationService;

    /**
     * Асинхронно запускает задачу чата и возвращает ее ID.
     */
    @PostMapping
    @Operation(summary = "Отправить сообщение в чат (асинхронный запуск)")
    public Mono<ResponseEntity<TaskSubmissionResponse>> chat(@Valid @RequestBody ChatRequest request) {
        return orchestrationService.processAsync(request.toUniversalRequest())
                .map(response -> new ResponseEntity<>(response, HttpStatus.ACCEPTED));
    }

    /**
     * Отправляет сообщение в чат и возвращает ответ в потоковом режиме.
     */
    @PostMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "Отправить сообщение в чат (потоковый ответ)")
    public Flux<UniversalResponse> chatStream(@Valid @RequestBody ChatRequest request) {
        return orchestrationService.processStream(request.toUniversalRequest());
    }
}
