package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.AgentOpsAbExperimentPromoteRequest;
import com.svedentsov.qa.agentops.api.dto.request.AgentOpsAbExperimentRequest;
import com.svedentsov.qa.agentops.api.dto.request.AgentOpsAbExperimentRunRequest;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsAbExperimentDetailsResponse;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsAbExperimentListResponse;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsAbExperimentRunProgressResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsAbExperimentCommandService;
import com.svedentsov.qa.agentops.application.service.AgentOpsAbExperimentDetailsService;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agentops/ab-experiments")
@RequiredArgsConstructor
@Tag(name = "AgentOps A/B-эксперименты", description = "A/B-анализ промптов и версий модели оценки")
public class AgentOpsAbExperimentController {

    private final AgentOpsAbExperimentDetailsService detailsService;
    private final AgentOpsAbExperimentCommandService commandService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping
    @Operation(summary = "Получить список A/B-экспериментов")
    public Mono<ResponseEntity<AgentOpsAbExperimentListResponse>> list(
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "25") int limit
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(detailsService.list(projectId, status, limit))
                .map(ResponseEntity::ok);
    }

    @PostMapping
    @Operation(summary = "Создать A/B-эксперимент")
    public Mono<ResponseEntity<AgentOpsAbExperimentDetailsResponse>> create(
            @RequestBody(required = false) AgentOpsAbExperimentRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(Mono.defer(() -> commandService.create(request)))
                .flatMap(detailsService::details)
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @GetMapping("/{experimentId}")
    @Operation(summary = "Получить детали A/B-эксперимента")
    public Mono<ResponseEntity<AgentOpsAbExperimentDetailsResponse>> details(@PathVariable UUID experimentId) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(detailsService.details(experimentId))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.notFound().build()));
    }

    @PostMapping("/{experimentId}/runs")
    @Operation(summary = "Запустить A/B-проверку")
    public Mono<ResponseEntity<AgentOpsAbExperimentRunProgressResponse>> launchRun(
            @PathVariable UUID experimentId,
            @RequestBody(required = false) AgentOpsAbExperimentRunRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(Mono.defer(() -> commandService.launchRun(experimentId, request)))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/{experimentId}/recalculate")
    @Operation(summary = "Пересчитать метрики A/B-эксперимента")
    public Mono<ResponseEntity<AgentOpsAbExperimentRunProgressResponse>> recalculate(
            @PathVariable UUID experimentId,
            @RequestBody(required = false) AgentOpsAbExperimentRunRequest request
    ) {
        AgentOpsAbExperimentRunRequest safeRequest = request == null
                ? AgentOpsAbExperimentRunRequest.builder().forceRecalculate(true).build()
                : AgentOpsAbExperimentRunRequest.builder()
                .requestedBy(request.requestedBy())
                .forceRecalculate(true)
                .build();
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(Mono.defer(() -> commandService.launchRun(experimentId, safeRequest)))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @GetMapping("/{experimentId}/progress")
    @Operation(summary = "Получить прогресс последнего A/B-запуска")
    public Mono<ResponseEntity<AgentOpsAbExperimentRunProgressResponse>> progress(@PathVariable UUID experimentId) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(commandService.getProgress(experimentId))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.notFound().build()));
    }

    @PostMapping("/{experimentId}/promote-variant")
    @Operation(summary = "Назначить вариант основной версией")
    public Mono<ResponseEntity<AgentOpsAbExperimentDetailsResponse>> promoteVariant(
            @PathVariable UUID experimentId,
            @RequestBody(required = false) AgentOpsAbExperimentPromoteRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(Mono.defer(() -> commandService.promoteVariant(experimentId, request)))
                .flatMap(detailsService::details)
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/{experimentId}/cancel")
    @Operation(summary = "Отменить последний выполняющийся A/B-запуск")
    public Mono<ResponseEntity<AgentOpsAbExperimentRunProgressResponse>> cancelRun(@PathVariable UUID experimentId) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(commandService.cancelRun(experimentId))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }
}
