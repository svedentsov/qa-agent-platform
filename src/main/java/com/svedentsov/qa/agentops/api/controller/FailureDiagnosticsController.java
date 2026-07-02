package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.FailureDiagnosticsRetryRequest;
import com.svedentsov.qa.agentops.api.dto.response.FailureDiagnosticsResponse;
import com.svedentsov.qa.agentops.api.dto.response.FailureDiagnosticsRetryResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.FailureDiagnosticsRetryService;
import com.svedentsov.qa.agentops.application.service.FailureDiagnosticsService;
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
@RequestMapping("/api/v1/agentops/runs")
@RequiredArgsConstructor
@Tag(name = "Диагностика ошибок AgentOps", description = "Рабочая область диагностики ошибок запусков AgentOps")
public class FailureDiagnosticsController {

    private final FailureDiagnosticsService diagnosticsService;
    private final FailureDiagnosticsRetryService retryService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping("/{runId}/failure-diagnostics")
    @Operation(summary = "Получить диагностику ошибки запуска AgentOps")
    public Mono<FailureDiagnosticsResponse> getFailureDiagnostics(
            @PathVariable UUID runId,
            @RequestParam(required = false) UUID modelVersionId,
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) String selectedStepCode,
            @RequestParam(defaultValue = "false") boolean includeTracePayload
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(diagnosticsService.getFailureDiagnostics(
                        runId,
                        modelVersionId,
                        projectId,
                        selectedStepCode,
                        includeTracePayload
                ));
    }

    @PostMapping("/{runId}/retry")
    @Operation(summary = "Повторить неуспешный запуск AgentOps")
    public Mono<ResponseEntity<FailureDiagnosticsRetryResponse>> retry(
            @PathVariable UUID runId,
            @RequestBody(required = false) FailureDiagnosticsRetryRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(retryService.retry(runId, request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }
}
