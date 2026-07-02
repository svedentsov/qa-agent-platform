package com.svedentsov.qa.web.api.controller;

import com.svedentsov.qa.orchestration.TaskOrchestrator;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
import com.svedentsov.qa.orchestration.handlers.PullModelHandler;
import com.svedentsov.qa.shared.exception.OllamaUnavailableException;
import com.svedentsov.qa.shared.llm.OllamaManagementService;
import com.svedentsov.qa.shared.task.TaskLifecycleService;
import com.svedentsov.qa.shared.task.TaskSubmissionResponse;
import com.svedentsov.qa.web.api.dto.PullModelRequest;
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

import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CancellationException;

@Slf4j
@RestController
@RequestMapping("/api/v1/models")
@RequiredArgsConstructor
@Tag(name = "Управление моделями", description = "API для управления моделями Ollama")
public class ModelsController {

    private final OllamaManagementService ollamaService;
    private final TaskOrchestrator taskOrchestrator;
    private final PullModelHandler pullModelHandler;
    private final TaskLifecycleService taskLifecycleService;

    @GetMapping
    @Operation(summary = "Получить список доступных моделей")
    public Mono<List<OllamaManagementService.ModelInfo>> list() {
        return ollamaService.listModels()
                .onErrorResume(OllamaUnavailableException.class, e -> {
                    log.warn("Ollama недоступен, возвращаем пустой список моделей: {}", e.getMessage());
                    return Mono.just(Collections.emptyList());
                });
    }

    @DeleteMapping("/{name}")
    @Operation(summary = "Удалить модель")
    public Mono<Void> delete(@PathVariable String name) {
        return ollamaService.deleteModel(name);
    }

    @PostMapping("/pull")
    @Operation(summary = "Скачать новую модель через фоновую задачу")
    public Mono<ResponseEntity<TaskSubmissionResponse>> pull(@Valid @RequestBody PullModelRequest request) {
        UniversalRequest universalRequest = new UniversalRequest(
                request.name(),
                UUID.randomUUID(),
                null, null, null, null, null, null, null, null, null, null, null
        );

        return taskOrchestrator.executeAsync(universalRequest, pullModelHandler)
                .map(ResponseEntity::ok);
    }

    @GetMapping(value = "/tasks/{taskId}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "Отслеживать прогресс задачи через поток событий")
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
