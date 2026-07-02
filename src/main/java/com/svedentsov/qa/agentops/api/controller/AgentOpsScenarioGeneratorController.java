package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.ScenarioCatalogQuery;
import com.svedentsov.qa.agentops.api.dto.request.ScenarioBulkStatusUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.ScenarioGenerationPresetRequest;
import com.svedentsov.qa.agentops.api.dto.request.ScenarioGenerationRequest;
import com.svedentsov.qa.agentops.api.dto.request.ScenarioSelectionRunRequest;
import com.svedentsov.qa.agentops.api.dto.request.ScenarioStatusUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.response.GeneratedScenarioCardResponse;
import com.svedentsov.qa.agentops.api.dto.response.GeneratedScenarioDetailsResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioBulkStatusUpdateResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioCatalogResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioGenerationEstimateResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioGenerationPreviewResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioGenerationPresetResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioGenerationProgressResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioGenerationRunResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioGeneratorContextResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioGeneratorWorkspaceResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioSelectionRunResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.AgentOpsScenarioCatalogService;
import com.svedentsov.qa.agentops.application.service.AgentOpsScenarioGeneratorService;
import com.svedentsov.qa.agentops.application.service.AgentOpsScenarioSelectionRunService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agentops/scenario-generator")
@RequiredArgsConstructor
@Tag(name = "Генератор сценариев AgentOps", description = "API каталога сценариев, сгенерированных с помощью ИИ")
public class AgentOpsScenarioGeneratorController {

    private final AgentOpsScenarioCatalogService catalogService;
    private final AgentOpsScenarioGeneratorService generatorService;
    private final AgentOpsScenarioSelectionRunService selectionRunService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping("/workspace")
    @Operation(summary = "Получить настройки рабочего пространства генератора сценариев")
    public Mono<ResponseEntity<ScenarioGeneratorWorkspaceResponse>> getWorkspace(
            @RequestParam(required = false) UUID projectId
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(catalogService.getWorkspace(projectId))
                .map(ResponseEntity::ok);
    }

    @GetMapping("/context")
    @Operation(summary = "Получить выбранного агента и контекст генерации")
    public Mono<ResponseEntity<ScenarioGeneratorContextResponse>> getContext(
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) String agentId,
            @RequestParam(required = false) String domainCode,
            @RequestParam(required = false) String goal,
            @RequestParam(required = false) String knowledgeSourceIds,
            @RequestParam(defaultValue = "30") int periodDays
    ) {
        List<UUID> sourceIds;
        try {
            sourceIds = parseUuidList(knowledgeSourceIds);
        } catch (IllegalArgumentException ignored) {
            return Mono.just(ResponseEntity.badRequest().build());
        }
        return permissionService.require("AGENTOPS_VIEW")
                .then(catalogService.getContext(projectId, agentId, domainCode, periodDays, goal, sourceIds))
                .map(ResponseEntity::ok);
    }

    @PostMapping("/generation-runs")
    @Operation(
            summary = "Сгенерировать тестовые сценарии для агента",
            description = "Использует настроенную языковую модель, версии промпта и конфигурации, режим ревью, обратную связь по повторной генерации и проверки качества. Импорт и экспорт генерации намеренно не входят в этот endpoint."
    )
    public Mono<ResponseEntity<ScenarioGenerationRunResponse>> generate(
            @RequestBody(required = false) ScenarioGenerationRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(Mono.defer(() -> generatorService.generate(request)))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/generation-runs/preview")
    @Operation(
            summary = "Предварительно проверить запуск генерации",
            description = "Выполняет пробную проверку готовности, проверку ограничения стоимости и безопасный предпросмотр промпта без создания сценариев."
    )
    public Mono<ResponseEntity<ScenarioGenerationPreviewResponse>> preview(
            @RequestBody(required = false) ScenarioGenerationRequest request
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(Mono.defer(() -> generatorService.preview(request)))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/estimate")
    @Operation(
            summary = "Оценить стоимость и длительность генерации сценариев",
            description = "Возвращает приблизительную оценку генерации. Операции импорта и экспорта намеренно не входят в этот endpoint."
    )
    public Mono<ResponseEntity<ScenarioGenerationEstimateResponse>> estimate(
            @RequestBody(required = false) ScenarioGenerationRequest request
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(Mono.defer(() -> generatorService.estimate(request)))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @GetMapping("/generation-runs/{generationRunId}/progress")
    @Operation(summary = "Получить прогресс запуска генерации")
    public Mono<ResponseEntity<ScenarioGenerationProgressResponse>> getProgress(@PathVariable UUID generationRunId) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(generatorService.progress(generationRunId))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.notFound().build()));
    }

    @PostMapping("/generation-runs/{generationRunId}/cancel")
    @Operation(summary = "Отменить выполняющуюся генерацию сценариев")
    public Mono<ResponseEntity<ScenarioGenerationProgressResponse>> cancelGeneration(@PathVariable UUID generationRunId) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(generatorService.cancel(generationRunId))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/generation-runs/{generationRunId}/retry")
    @Operation(summary = "Повторить генерацию сценариев с исходными параметрами запуска")
    public Mono<ResponseEntity<ScenarioGenerationRunResponse>> retryGeneration(@PathVariable UUID generationRunId) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(generatorService.retry(generationRunId))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @GetMapping(value = "/generation-runs/{generationRunId}/progress/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "Передавать прогресс запуска генерации потоком событий")
    public Flux<ServerSentEvent<ScenarioGenerationProgressResponse>> streamProgress(@PathVariable UUID generationRunId) {
        return permissionService.require("AGENTOPS_VIEW")
                .thenMany(Flux.interval(Duration.ZERO, Duration.ofSeconds(2))
                        .flatMap(tick -> generatorService.progress(generationRunId))
                        .takeUntil(this::terminal)
                        .take(150))
                .map(progress -> ServerSentEvent.builder(progress)
                        .event("generation-progress")
                        .build());
    }

    @GetMapping("/scenarios")
    @Operation(summary = "Получить каталог сгенерированных сценариев")
    public Mono<ResponseEntity<ScenarioCatalogResponse>> getCatalog(
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) String agentId,
            @RequestParam(required = false) UUID generationRunId,
            @RequestParam(defaultValue = "generated") String tab,
            @RequestParam(required = false) String query,
            @RequestParam(defaultValue = "all") String checkType,
            @RequestParam(defaultValue = "all") String confidence,
            @RequestParam(defaultValue = "all") String duplicates,
            @RequestParam(defaultValue = "all") String coverage,
            @RequestParam(defaultValue = "all") String cost,
            @RequestParam(defaultValue = "all") String requiresManualApproval,
            @RequestParam(defaultValue = "relevance") String sort,
            @RequestParam(defaultValue = "desc") String direction,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        ScenarioCatalogQuery catalogQuery = ScenarioCatalogQuery.builder()
                .projectId(projectId)
                .agentId(agentId)
                .generationRunId(generationRunId)
                .tab(tab)
                .query(query)
                .checkType(checkType)
                .confidence(confidence)
                .duplicates(duplicates)
                .coverage(coverage)
                .cost(cost)
                .requiresManualApproval(requiresManualApproval)
                .sort(sort)
                .direction(direction)
                .page(page)
                .size(size)
                .build();
        return permissionService.require("AGENTOPS_VIEW")
                .then(catalogService.getCatalog(catalogQuery))
                .map(ResponseEntity::ok);
    }

    @GetMapping("/scenarios/{scenarioId}")
    @Operation(summary = "Получить детали сгенерированного сценария")
    public Mono<ResponseEntity<GeneratedScenarioDetailsResponse>> getDetails(@PathVariable UUID scenarioId) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(catalogService.getDetails(scenarioId))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.notFound().build()));
    }

    @PostMapping("/scenarios/{scenarioId}/duplicates/{duplicateId}/dismiss")
    @Operation(summary = "Отклонить связь с дубликатом для сгенерированного сценария")
    public Mono<ResponseEntity<GeneratedScenarioDetailsResponse>> dismissDuplicate(
            @PathVariable UUID scenarioId,
            @PathVariable UUID duplicateId
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(catalogService.dismissDuplicate(scenarioId, duplicateId))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/scenarios/{scenarioId}/duplicates/{duplicateId}/archive-current")
    @Operation(summary = "Архивировать текущий сгенерированный сценарий при разборе риска дубликата")
    public Mono<ResponseEntity<GeneratedScenarioDetailsResponse>> archiveCurrentDuplicate(
            @PathVariable UUID scenarioId,
            @PathVariable UUID duplicateId
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(catalogService.archiveCurrentDuplicate(scenarioId, duplicateId))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/scenarios/{scenarioId}/duplicates/{duplicateId}/archive-duplicate")
    @Operation(summary = "Архивировать сгенерированный сценарий-дубликат, если это возможно")
    public Mono<ResponseEntity<GeneratedScenarioDetailsResponse>> archiveDuplicate(
            @PathVariable UUID scenarioId,
            @PathVariable UUID duplicateId
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(catalogService.archiveDuplicate(scenarioId, duplicateId))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PatchMapping("/scenarios/{scenarioId}/status")
    @Operation(summary = "Обновить статус сгенерированного сценария")
    public Mono<ResponseEntity<GeneratedScenarioCardResponse>> updateStatus(
            @PathVariable UUID scenarioId,
            @RequestBody(required = false) ScenarioStatusUpdateRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(catalogService.updateStatus(scenarioId, request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PatchMapping("/scenarios/status")
    @Operation(
            summary = "Массово обновить статусы сгенерированных сценариев",
            description = "Применяет действия процесса ревью к выбранным сценариям, например утверждение, перевод в черновик или архивирование."
    )
    public Mono<ResponseEntity<ScenarioBulkStatusUpdateResponse>> updateStatuses(
            @RequestBody(required = false) ScenarioBulkStatusUpdateRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(catalogService.updateStatuses(request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/scenarios/{scenarioId}/publish")
    @Operation(summary = "Опубликовать сгенерированный сценарий в пакет сценариев AgentOps")
    public Mono<ResponseEntity<GeneratedScenarioCardResponse>> publish(@PathVariable UUID scenarioId) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(selectionRunService.publish(scenarioId))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/scenarios/run-selected")
    @Operation(summary = "Запустить выбранные сгенерированные сценарии через среду выполнения качества поддержки")
    public Mono<ResponseEntity<ScenarioSelectionRunResponse>> runSelected(
            @RequestBody(required = false) ScenarioSelectionRunRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(selectionRunService.runSelected(request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/presets")
    @Operation(summary = "Сохранить пресет генерации сценариев")
    public Mono<ResponseEntity<ScenarioGenerationPresetResponse>> savePreset(
            @RequestBody(required = false) ScenarioGenerationPresetRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(catalogService.savePreset(request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    private boolean terminal(ScenarioGenerationProgressResponse progress) {
        return progress != null
                && ("completed".equalsIgnoreCase(progress.status())
                || "failed".equalsIgnoreCase(progress.status())
                || "cancelled".equalsIgnoreCase(progress.status())
                || "dry_run".equalsIgnoreCase(progress.status()));
    }

    private List<UUID> parseUuidList(String rawIds) {
        if (rawIds == null || rawIds.isBlank()) {
            return List.of();
        }
        return Arrays.stream(rawIds.split(","))
                .map(String::trim)
                .filter(value -> !value.isBlank())
                .map(UUID::fromString)
                .toList();
    }
}
