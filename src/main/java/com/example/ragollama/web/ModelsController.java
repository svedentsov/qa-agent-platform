package com.example.ragollama.web;

import com.example.ragollama.orchestration.TaskOrchestrator;
import com.example.ragollama.orchestration.dto.UniversalRequest;
import com.example.ragollama.orchestration.dto.UniversalResponse;
import com.example.ragollama.orchestration.handlers.PullModelHandler;
import com.example.ragollama.shared.llm.OllamaManagementService;
import com.example.ragollama.shared.task.TaskLifecycleService;
import com.example.ragollama.shared.task.TaskSubmissionResponse;
import com.example.ragollama.web.dto.PullModelRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CancellationException;

/**
 * REST-контроллер для управления моделями Ollama.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/models")
@RequiredArgsConstructor
@Tag(name = "Models Management", description = "API для управления LLM моделями в Ollama")
public class ModelsController {

    private final OllamaManagementService ollamaService;
    private final TaskOrchestrator taskOrchestrator;
    private final PullModelHandler pullModelHandler;
    private final TaskLifecycleService taskLifecycleService;

    @GetMapping
    @Operation(summary = "Получить список доступных моделей")
    public Mono<List<OllamaManagementService.ModelInfo>> list() {
        return ollamaService.listModels();
    }

    @DeleteMapping("/{name}")
    @Operation(summary = "Удалить модель")
    public Mono<Void> delete(@PathVariable String name) {
        return ollamaService.deleteModel(name);
    }

    @PostMapping("/pull")
    @Operation(summary = "Скачать новую модель (Запуск задачи)")
    public Mono<ResponseEntity<TaskSubmissionResponse>> pull(@Valid @RequestBody PullModelRequest request) {
        // Создаем универсальный запрос для оркестратора
        UniversalRequest universalRequest = new UniversalRequest(
                request.name(),
                UUID.randomUUID(),
                null, null, null, null, null, null
        );

        return taskOrchestrator.executeAsync(universalRequest, pullModelHandler)
                .map(ResponseEntity::ok);
    }

    @GetMapping(value = "/tasks/{taskId}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "Отслеживать прогресс задачи (SSE)")
    public Flux<UniversalResponse> trackTask(@PathVariable UUID taskId) {
        return taskLifecycleService.getTaskStream(taskId)
                .orElse(Flux.just(new UniversalResponse.Error("Задача не найдена или уже завершена.")))
                .onErrorResume(e -> {
                    if (e instanceof CancellationException) {
                        log.debug("Клиент отменил подписку на поток задачи {}", taskId);
                        return Flux.empty();
                    }
                    log.error("Ошибка в потоке отслеживания задачи {}: {}", taskId, e.getMessage());
                    return Flux.just(new UniversalResponse.Error("Ошибка потока: " + e.getMessage()));
                });
    }

    @DeleteMapping("/tasks/{taskId}")
    @Operation(summary = "Отменить задачу скачивания")
    public Mono<ResponseEntity<Void>> cancelTask(@PathVariable UUID taskId) {
        return taskLifecycleService.cancel(taskId)
                .thenReturn(ResponseEntity.noContent().build());
    }
}
