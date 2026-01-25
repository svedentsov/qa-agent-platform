package com.example.ragollama.orchestration.api;

import com.example.ragollama.orchestration.UniversalFacade;
import com.example.ragollama.orchestration.dto.UniversalRequest;
import com.example.ragollama.orchestration.dto.UniversalResponse;
import com.example.ragollama.shared.task.TaskSubmissionResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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
 * Универсальный контроллер — единственная точка входа для всех AI-взаимодействий.
 * <p>
 * Заменяет собой устаревшие RagController и ChatController. Использует семантическую
 * маршрутизацию для определения типа задачи (RAG, Chat, Кодогенерация и т.д.).
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/orchestrator")
@RequiredArgsConstructor
@Tag(name = "Universal AI Orchestrator", description = "Единый API для всех типов запросов (RAG, Chat, Agents)")
public class UniversalController {

    private final UniversalFacade universalFacade;

    /**
     * Асинхронно запускает выполнение задачи.
     *
     * @param request Унифицированный запрос.
     * @return ID задачи для отслеживания через /api/v1/tasks/{id}.
     */
    @PostMapping("/ask")
    @Operation(summary = "Универсальный асинхронный запрос (Запрос-Ответ)")
    @ApiResponse(responseCode = "202", description = "Задача принята")
    public Mono<ResponseEntity<TaskSubmissionResponse>> ask(@Valid @RequestBody UniversalRequest request) {
        return universalFacade.processAsync(request)
                .map(response -> new ResponseEntity<>(response, HttpStatus.ACCEPTED));
    }

    /**
     * Обрабатывает запрос в потоковом режиме.
     *
     * @param request Унифицированный запрос.
     * @return SSE поток с контентом и метаданными.
     */
    @PostMapping(value = "/ask-stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "Универсальный потоковый запрос (SSE)")
    public Flux<UniversalResponse> askStream(@Valid @RequestBody UniversalRequest request) {
        return universalFacade.processStream(request);
    }
}
