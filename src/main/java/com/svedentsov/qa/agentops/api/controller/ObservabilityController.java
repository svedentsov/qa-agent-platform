package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.CostPerformanceQuery;
import com.svedentsov.qa.agentops.api.dto.response.CostPerformanceDashboardResponse;
import com.svedentsov.qa.agentops.application.service.ObservabilityDashboardService;
import com.svedentsov.qa.shared.metrics.MetricService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agentops/observability")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "AgentOps Observability", description = "API for cost and performance observability dashboards")
public class ObservabilityController {

    private final ObservabilityDashboardService dashboardService;
    private final MetricService metricService;

    @GetMapping("/cost-performance")
    @Operation(summary = "Get aggregated observability dashboard for cost and performance")
    public Mono<ResponseEntity<CostPerformanceDashboardResponse>> getCostPerformance(
            @Parameter(description = "Period start")
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant start,
            @Parameter(description = "Period end")
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant end,
            @Parameter(description = "Compare period start")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant compareStart,
            @Parameter(description = "Compare period end")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant compareEnd,
            @Parameter(description = "Granularity: hour|day|week")
            @RequestParam(defaultValue = "day") String granularity,
            @Parameter(description = "Project id")
            @RequestParam(required = false) UUID projectId,
            @Parameter(description = "Agent group filter")
            @RequestParam(required = false) String agentGroup,
            @Parameter(description = "Model filter")
            @RequestParam(required = false) String model,
            ServerWebExchange exchange
    ) {
        String requestId = exchange.getRequest().getId();

        CostPerformanceQuery query = CostPerformanceQuery.builder()
                .start(start)
                .end(end)
                .compareStart(compareStart)
                .compareEnd(compareEnd)
                .granularity(granularity)
                .projectId(projectId)
                .agentGroup(agentGroup)
                .model(model)
                .build();

        log.info("AgentOps cost-performance request: requestId={}, start={}, end={}, projectId={}, granularity={}",
                requestId, start, end, projectId, granularity);

        return dashboardService.getCostPerformanceDashboard(query)
                .map(ResponseEntity::ok)
                .doOnError(IllegalArgumentException.class, e ->
                {
                    log.warn("AgentOps cost-performance bad request: requestId={}, reason={}", requestId, e.getMessage());
                    metricService.incrementAgentOpsError("/cost-performance", 400);
                })
                .onErrorResume(IllegalArgumentException.class, e -> Mono.just(ResponseEntity.badRequest().build()));
    }
}
