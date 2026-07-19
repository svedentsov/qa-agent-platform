package com.svedentsov.qa.web.api.controller;

import com.svedentsov.qa.assistant.contract.AssistantErrorCode;
import com.svedentsov.qa.assistant.contract.AssistantModelTaskPort;
import com.svedentsov.qa.assistant.contract.AssistantStreamEvent;
import com.svedentsov.qa.assistant.contract.AssistantTaskEventPort;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.AuthorizationResourceScope;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationService;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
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
import reactor.adapter.JdkFlowAdapter;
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
    private final AssistantModelTaskPort modelTaskPort;
    private final AssistantTaskEventPort taskEventPort;
    private final TaskLifecycleService taskLifecycleService;
    private final PermissionDecisionService permissionDecisionService;
    private final BackgroundAuthorizationService backgroundAuthorizationService;

    @GetMapping
    @Operation(summary = "Получить список доступных моделей")
    public Mono<List<OllamaManagementService.ModelInfo>> list() {
        return permissionDecisionService.requireAdminControlPlane(IamPermissionCatalog.SYSTEM_SETTINGS_VIEW)
                .then(Mono.defer(ollamaService::listModels))
                .onErrorResume(OllamaUnavailableException.class, e -> {
                    log.warn("Ollama недоступен, возвращаем пустой список моделей: {}", e.getMessage());
                    return Mono.just(Collections.emptyList());
                });
    }

    @DeleteMapping("/{name}")
    @Operation(summary = "Удалить модель")
    public Mono<Void> delete(@PathVariable String name) {
        return permissionDecisionService.requireAdminControlPlane(IamPermissionCatalog.SYSTEM_SETTINGS_MANAGE)
                .then(Mono.defer(() -> ollamaService.deleteModel(name)));
    }

    @PostMapping("/pull")
    @Operation(summary = "Скачать новую модель через фоновую задачу")
    public Mono<ResponseEntity<TaskSubmissionResponse>> pull(@Valid @RequestBody PullModelRequest request) {
        return permissionDecisionService.requireAdminControlPlane(IamPermissionCatalog.SYSTEM_SETTINGS_MANAGE)
                .then(Mono.defer(() -> backgroundAuthorizationService.capture(
                        IamPermissionCatalog.SYSTEM_SETTINGS_MANAGE,
                        AuthorizationResourceScope.instance("model:" + request.name())
                )))
                .flatMap(snapshot -> Mono.from(JdkFlowAdapter.flowPublisherToFlux(
                                modelTaskPort.pull(request.name(), UUID.randomUUID(), snapshot)))
                        .map(submission -> new TaskSubmissionResponse(submission.taskId()))
                        .map(ResponseEntity::ok));
    }

    @GetMapping(value = "/tasks/{taskId}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "Отслеживать прогресс задачи через поток событий")
    public Flux<AssistantStreamEvent> trackTask(@PathVariable UUID taskId) {
        return permissionDecisionService.requireAdminControlPlane(IamPermissionCatalog.SYSTEM_SETTINGS_VIEW)
                .thenMany(Flux.defer(() -> taskEventPort.stream(taskId)
                .map(JdkFlowAdapter::flowPublisherToFlux)
                .orElseGet(() -> Flux.just(taskEventPort.error(
                        AssistantErrorCode.VALIDATION, "Задача не найдена или уже завершена.")))
                .onErrorResume(e -> {
                    if (e instanceof CancellationException) {
                        log.debug("Клиент отменил подписку на поток задачи {}", taskId);
                        return Flux.empty();
                    }
                    log.error("Ошибка в потоке отслеживания задачи {}: {}", taskId, e.getMessage());
                    return Flux.just(taskEventPort.error(e));
                })));
    }

    @DeleteMapping("/tasks/{taskId}")
    @Operation(summary = "Отменить задачу скачивания")
    public Mono<ResponseEntity<Void>> cancelTask(@PathVariable UUID taskId) {
        return permissionDecisionService.requireAdminControlPlane(IamPermissionCatalog.SYSTEM_SETTINGS_MANAGE)
                .then(Mono.defer(() -> taskLifecycleService.cancel(taskId)))
                .thenReturn(ResponseEntity.noContent().build());
    }
}
