package com.example.ragollama.rag.api;

import com.example.ragollama.orchestration.OrchestrationService;
import com.example.ragollama.orchestration.dto.UniversalResponse;
import com.example.ragollama.rag.api.dto.RagQueryRequest;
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
 * Контроллер для выполнения RAG-запросов, полностью адаптированный
 * под неблокирующую модель Spring WebFlux.
 */
@RestController
@RequestMapping("/api/v1/rag")
@RequiredArgsConstructor
@Tag(name = "RAG Controller", description = "Основной API для выполнения RAG-запросов")
public class RagController {

    private final OrchestrationService orchestrationService;

    /**
     * Асинхронно запускает RAG-задачу и возвращает ее ID.
     * <p>
     * Метод теперь возвращает {@code Mono<ResponseEntity>}, что соответствует
     * лучшим практикам WebFlux.
     *
     * @param request DTO с запросом пользователя.
     * @return {@link Mono} с {@link ResponseEntity}, содержащим ID задачи.
     */
    @PostMapping("/query")
    @Operation(summary = "Задать вопрос к базе знаний (асинхронный запуск)")
    public Mono<ResponseEntity<TaskSubmissionResponse>> query(@Valid @RequestBody RagQueryRequest request) {
        return orchestrationService.processAsync(request.toUniversalRequest())
                .map(response -> new ResponseEntity<>(response, HttpStatus.ACCEPTED));
    }

    /**
     * Запускает RAG-запрос и возвращает ответ в потоковом режиме.
     *
     * @param request DTO с запросом пользователя.
     * @return {@link Flux}, который будет передавать события {@link UniversalResponse}.
     */
    @PostMapping(value = "/query/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "Задать вопрос к базе знаний (потоковый ответ)")
    public Flux<UniversalResponse> queryStream(@Valid @RequestBody RagQueryRequest request) {
        return orchestrationService.processStream(request.toUniversalRequest());
    }
}
