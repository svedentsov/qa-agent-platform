package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.RunMonitoringActionRequest;
import com.svedentsov.qa.agentops.api.dto.request.RunMonitoringDecisionRequest;
import com.svedentsov.qa.agentops.api.dto.request.RunToScenarioDraftRequest;
import com.svedentsov.qa.agentops.api.dto.response.RunMonitoringActionResponse;
import com.svedentsov.qa.agentops.api.dto.response.RunMonitoringDecisionResponse;
import com.svedentsov.qa.agentops.api.dto.response.RunMonitoringRecentRunsResponse;
import com.svedentsov.qa.agentops.api.dto.response.RunMonitoringResponse;
import com.svedentsov.qa.agentops.api.dto.response.RunToScenarioDraftResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsRunScenarioDraftService;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.RunMonitoringService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agentops/runs")
@RequiredArgsConstructor
@Tag(name = "Мониторинг AgentOps-прогона", description = "Фасад живого мониторинга AgentOps-прогонов")
public class RunMonitoringController {

    private final RunMonitoringService monitoringService;
    private final AgentOpsRunScenarioDraftService runScenarioDraftService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping("/monitoring/recent")
    @Operation(summary = "Получить последние AgentOps-прогоны для стартового экрана мониторинга")
    public Mono<ResponseEntity<RunMonitoringRecentRunsResponse>> getRecentMonitoringRuns(
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false, defaultValue = "12") Integer limit
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(monitoringService.listRecentRuns(projectId, limit))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @GetMapping("/{runId}/monitoring")
    @Operation(summary = "Получить снимок живого мониторинга AgentOps-прогона")
    public Mono<ResponseEntity<RunMonitoringResponse>> getMonitoringSnapshot(
            @PathVariable UUID runId,
            @RequestParam(required = false) UUID modelVersionId,
            @RequestParam(required = false) UUID projectId
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(monitoringService.getSnapshot(runId, modelVersionId, projectId))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @GetMapping(value = "/{runId}/monitoring/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "Получать поток снимков живого мониторинга AgentOps-прогона")
    public Flux<ServerSentEvent<RunMonitoringResponse>> streamMonitoringSnapshots(
            @PathVariable UUID runId,
            @RequestParam(required = false) UUID modelVersionId,
            @RequestParam(required = false) UUID projectId
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .thenMany(Flux.interval(Duration.ZERO, Duration.ofSeconds(2))
                        .flatMap(tick -> monitoringService.getSnapshot(runId, modelVersionId, projectId))
                        .takeUntil(RunMonitoringResponse::terminalSnapshot)
                        .take(150))
                .map(snapshot -> ServerSentEvent.builder(snapshot)
                        .id(snapshot.header() == null
                                ? null
                                : snapshot.header().runId() + ":" + (snapshot.pageState() == null ? "" : snapshot.pageState().generatedAt()))
                        .event("run-monitoring")
                        .build())
                .onErrorResume(error -> Flux.just(ServerSentEvent.<RunMonitoringResponse>builder()
                        .event("run-monitoring-error")
                        .comment(error.getMessage())
                        .build()));
    }

    @PostMapping("/{runId}/monitoring/decision")
    @Operation(summary = "Зафиксировать решение оператора со страницы мониторинга прогона")
    public Mono<ResponseEntity<RunMonitoringDecisionResponse>> submitMonitoringDecision(
            @PathVariable UUID runId,
            @RequestBody(required = false) RunMonitoringDecisionRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(monitoringService.submitDecision(runId, request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/{runId}/monitoring/actions")
    @Operation(summary = "Выполнить управляющее действие со страницы мониторинга прогона")
    public Mono<ResponseEntity<RunMonitoringActionResponse>> submitMonitoringAction(
            @PathVariable UUID runId,
            @RequestBody(required = false) RunMonitoringActionRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(monitoringService.submitAction(runId, request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/{runId}/scenario-drafts")
    @Operation(summary = "Создать черновик сценария из фактического AgentOps-прогона")
    public Mono<ResponseEntity<RunToScenarioDraftResponse>> createScenarioDraftFromRun(
            @PathVariable UUID runId,
            @RequestBody(required = false) RunToScenarioDraftRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(runScenarioDraftService.createDraft(runId, request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }
}
