package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.MetricRiskDashboardResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.MetricRiskDashboardService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agentops/metrics")
@RequiredArgsConstructor
@Tag(name = "Панель риска метрики AgentOps", description = "Операционные панели детализации метрик")
public class MetricRiskDashboardController {

    private final MetricRiskDashboardService dashboardService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping("/{metricCode}/risk-dashboard")
    @Operation(summary = "Получить операционную панель риска для метрики")
    public Mono<MetricRiskDashboardResponse> getRiskDashboard(
            @Parameter(description = "Код метрики, например hallucination_risk")
            @PathVariable String metricCode,
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) UUID modelVersionId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant start,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant end,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant compareStart,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant compareEnd,
            @RequestParam(required = false) String agentName,
            @RequestParam(required = false) String agentLevel,
            @RequestParam(required = false) String scenarioPackageCode,
            @RequestParam(required = false) String environment,
            @RequestParam(required = false) String modelName,
            @RequestParam(required = false) String granularity,
            @RequestParam(defaultValue = "20") int limit
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(dashboardService.getDashboard(
                        metricCode,
                        projectId,
                        modelVersionId,
                        start,
                        end,
                        compareStart,
                        compareEnd,
                        agentName,
                        agentLevel,
                        scenarioPackageCode,
                        environment,
                        modelName,
                        granularity,
                        limit
                ));
    }

    @GetMapping("/{metricCode}/risk-dashboard/runs")
    @Operation(summary = "Получить запуски панели риска метрики для детализации")
    public Mono<List<MetricRiskDashboardResponse.LatestRunDto>> getRiskDashboardRuns(
            @Parameter(description = "Код метрики, например hallucination_risk")
            @PathVariable String metricCode,
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) UUID modelVersionId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant start,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant end,
            @RequestParam(required = false) String agentName,
            @RequestParam(required = false) String agentLevel,
            @RequestParam(required = false) String scenarioPackageCode,
            @RequestParam(required = false) String environment,
            @RequestParam(required = false) String modelName,
            @RequestParam(required = false) BigDecimal minValue,
            @RequestParam(required = false) BigDecimal maxValue,
            @RequestParam(defaultValue = "true") boolean includeMin,
            @RequestParam(defaultValue = "false") boolean includeMax,
            @RequestParam(defaultValue = "false") boolean criticalOnly,
            @RequestParam(defaultValue = "50") int limit
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(dashboardService.getDashboardRuns(
                        metricCode,
                        projectId,
                        modelVersionId,
                        start,
                        end,
                        agentName,
                        agentLevel,
                        scenarioPackageCode,
                        environment,
                        modelName,
                        minValue,
                        maxValue,
                        includeMin,
                        includeMax,
                        criticalOnly,
                        limit
                ));
    }
}
