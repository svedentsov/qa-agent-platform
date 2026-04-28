package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.SignalMetricMappingExplainRequest;
import com.svedentsov.qa.agentops.api.dto.response.SignalMetricMappingResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.SignalMetricMappingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agentops/signal-metric-mappings")
@RequiredArgsConstructor
@Tag(name = "AgentOps: маппинг сигналов к метрикам", description = "Объяснимое преобразование сырых сигналов в производные сигналы и итоговые метрики")
public class SignalMetricMappingController {

    private final SignalMetricMappingService signalMetricMappingService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping
    @Operation(summary = "Получить маппинги сигналов к метрикам")
    public Mono<SignalMetricMappingResponse> getMappings(
            @RequestParam(required = false) String query,
            @RequestParam(required = false) String metricGroup,
            @RequestParam(required = false) String domain,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Boolean includeInactive,
            @RequestParam(required = false) UUID modelVersionId,
            @RequestParam(required = false) UUID runId,
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) String agentName,
            @RequestParam(required = false) String agentLevel,
            @RequestParam(required = false) String selectedMappingId,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(defaultValue = "metric") String sort
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(signalMetricMappingService.getMappings(
                        query,
                        metricGroup,
                        domain,
                        status,
                        includeInactive,
                        modelVersionId,
                        runId,
                        projectId,
                        agentName,
                        agentLevel,
                        selectedMappingId,
                        offset,
                        limit,
                        sort
                ));
    }

    @GetMapping("/filters")
    @Operation(summary = "Получить фильтры маппингов сигналов к метрикам")
    public Mono<SignalMetricMappingResponse.SignalMetricMappingFiltersDto> getFilters(
            @RequestParam(required = false) UUID modelVersionId
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(signalMetricMappingService.getFilters(modelVersionId));
    }

    @GetMapping("/{mappingId}")
    @Operation(summary = "Получить детали выбранного маппинга сигнала к метрике")
    public Mono<SignalMetricMappingResponse.SelectedSignalMetricChainDto> getMappingDetail(
            @PathVariable String mappingId,
            @RequestParam(required = false) UUID modelVersionId,
            @RequestParam(required = false) UUID runId,
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) String agentName,
            @RequestParam(required = false) String agentLevel
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(signalMetricMappingService.getMappingDetail(mappingId, modelVersionId, runId, projectId, agentName, agentLevel));
    }

    @PostMapping("/{mappingId}/explain")
    @Operation(summary = "Объяснить выбранный маппинг сигнала к метрике с переданными значениями")
    public Mono<SignalMetricMappingResponse.SelectedSignalMetricChainDto> explain(
            @PathVariable String mappingId,
            @RequestBody(required = false) SignalMetricMappingExplainRequest request
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(signalMetricMappingService.explain(mappingId, request));
    }

    @ExceptionHandler(SignalMetricMappingService.SignalMetricMappingNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public Map<String, String> handleMappingNotFound(SignalMetricMappingService.SignalMetricMappingNotFoundException exception) {
        return Map.of(
                "error", "signal_metric_mapping_not_found",
                "message", exception.getMessage()
        );
    }
}
