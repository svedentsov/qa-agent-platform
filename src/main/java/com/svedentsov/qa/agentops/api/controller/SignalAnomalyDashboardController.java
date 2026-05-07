package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.SignalAnomalyDashboardResponse;
import com.svedentsov.qa.agentops.application.query.SignalAnomalyDashboardQuery;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.SignalAnomalyDashboardService;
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

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agentops/signal-anomalies")
@RequiredArgsConstructor
@Tag(name = "AgentOps: аномалии сигналов", description = "Дашборд обнаружения аномалий на уровне сигналов")
public class SignalAnomalyDashboardController {

    private final SignalAnomalyDashboardService dashboardService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping("/dashboard")
    @Operation(summary = "Получить дашборд центра аномалий сигналов")
    public Mono<SignalAnomalyDashboardResponse> getDashboard(
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) UUID modelVersionId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant start,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant end,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant compareStart,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant compareEnd,
            @RequestParam(required = false) String agentName,
            @RequestParam(required = false) String agentLevel,
            @RequestParam(required = false) String environment,
            @RequestParam(required = false) String severity,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String signalCode,
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(defaultValue = "10") int relatedRunLimit
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(dashboardService.getDashboard(new SignalAnomalyDashboardQuery(
                        projectId,
                        modelVersionId,
                        start,
                        end,
                        compareStart,
                        compareEnd,
                        null,
                        null,
                        agentName,
                        agentLevel,
                        environment,
                        severity,
                        status,
                        signalCode,
                        limit,
                        relatedRunLimit
                )));
    }

    @GetMapping("/{signalCode}")
    @Operation(summary = "Получить детали аномалии выбранного сигнала")
    public Mono<SignalAnomalyDashboardResponse.SelectedSignalDto> getSignalDetails(
            @Parameter(description = "Код сигнала, например hallucination_rate")
            @PathVariable String signalCode,
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) UUID modelVersionId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant start,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant end,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant compareStart,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant compareEnd,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant anomalyStart,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant anomalyEnd,
            @RequestParam(required = false) String agentName,
            @RequestParam(required = false) String agentLevel,
            @RequestParam(required = false) String environment,
            @RequestParam(defaultValue = "10") int relatedRunLimit
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(dashboardService.getSignalDetails(new SignalAnomalyDashboardQuery(
                        projectId,
                        modelVersionId,
                        start,
                        end,
                        compareStart,
                        compareEnd,
                        anomalyStart,
                        anomalyEnd,
                        agentName,
                        agentLevel,
                        environment,
                        null,
                        null,
                        signalCode,
                        1,
                        relatedRunLimit
                )));
    }

    @GetMapping("/{signalCode}/runs")
    @Operation(summary = "Получить связанные запуски для окна аномалии сигнала")
    public Mono<List<SignalAnomalyDashboardResponse.RelatedRunDto>> getRelatedRuns(
            @Parameter(description = "Код сигнала, например hallucination_rate")
            @PathVariable String signalCode,
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) UUID modelVersionId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant start,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant end,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant anomalyStart,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant anomalyEnd,
            @RequestParam(required = false) String agentName,
            @RequestParam(required = false) String agentLevel,
            @RequestParam(required = false) String environment,
            @RequestParam(defaultValue = "25") int relatedRunLimit
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(dashboardService.getRelatedRuns(new SignalAnomalyDashboardQuery(
                        projectId,
                        modelVersionId,
                        start,
                        end,
                        null,
                        null,
                        anomalyStart,
                        anomalyEnd,
                        agentName,
                        agentLevel,
                        environment,
                        null,
                        null,
                        signalCode,
                        1,
                        relatedRunLimit
                )));
    }
}
