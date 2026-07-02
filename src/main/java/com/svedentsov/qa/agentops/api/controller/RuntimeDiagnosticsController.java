package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.RuntimeDiagnosticsRequest;
import com.svedentsov.qa.agentops.api.dto.response.RuntimeDiagnosticsResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.RuntimeDiagnosticsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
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
@Tag(name = "Диагностика выполнения AgentOps", description = "Единая диагностика выполнения запуска ИИ-агента")
public class RuntimeDiagnosticsController {

    private final RuntimeDiagnosticsService diagnosticsService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping("/{runId}/runtime-diagnostics")
    @Operation(summary = "Получить сводную диагностику выполнения запуска ИИ-агента")
    public Mono<ResponseEntity<RuntimeDiagnosticsResponse>> getRuntimeDiagnostics(
            @PathVariable UUID runId,
            @RequestParam(required = false) UUID modelVersionId,
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) UUID baselineRunId,
            @RequestParam(defaultValue = "false") boolean includeTracePayload,
            @RequestParam(required = false) String eventSource,
            @RequestParam(required = false) String eventType,
            @RequestParam(required = false) String eventStatus,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort
    ) {
        RuntimeDiagnosticsRequest request = RuntimeDiagnosticsRequest.builder()
                .modelVersionId(modelVersionId)
                .projectId(projectId)
                .baselineRunId(baselineRunId)
                .includeTracePayload(includeTracePayload)
                .eventSource(eventSource)
                .eventType(eventType)
                .eventStatus(eventStatus)
                .search(search)
                .page(page)
                .size(size)
                .sort(sort)
                .build();
        return permissionService.require("AGENTOPS_VIEW")
                .then(diagnosticsService.getRuntimeDiagnostics(runId, request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @GetMapping(value = "/{runId}/runtime-diagnostics/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "Подписаться на обновления диагностики выполнения запуска ИИ-агента в реальном времени")
    public Flux<ServerSentEvent<RuntimeDiagnosticsResponse>> streamRuntimeDiagnostics(
            @PathVariable UUID runId,
            @RequestParam(required = false) UUID modelVersionId,
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) UUID baselineRunId,
            @RequestParam(defaultValue = "false") boolean includeTracePayload,
            @RequestParam(required = false) String eventSource,
            @RequestParam(required = false) String eventType,
            @RequestParam(required = false) String eventStatus,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort
    ) {
        RuntimeDiagnosticsRequest request = RuntimeDiagnosticsRequest.builder()
                .modelVersionId(modelVersionId)
                .projectId(projectId)
                .baselineRunId(baselineRunId)
                .includeTracePayload(includeTracePayload)
                .eventSource(eventSource)
                .eventType(eventType)
                .eventStatus(eventStatus)
                .search(search)
                .page(page)
                .size(size)
                .sort(sort)
                .build();
        return permissionService.require("AGENTOPS_VIEW")
                .thenMany(Flux.interval(Duration.ZERO, Duration.ofSeconds(2))
                        .flatMap(tick -> diagnosticsService.getRuntimeDiagnostics(runId, request))
                        .map(response -> ServerSentEvent.builder(response)
                                .event(response.pageState().terminal() ? "diagnostics-terminal" : "diagnostics")
                                .id(response.pageState().generatedAt().toString())
                                .build())
                        .takeUntil(event -> event.data() != null && event.data().pageState().terminal()));
    }
}
