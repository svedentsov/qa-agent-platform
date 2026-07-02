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
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agentops/observability")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "Детали наблюдаемости AgentOps", description = "API для детальных виджетов наблюдаемости")
public class ObservabilityDetailsController {

    private final ObservabilityDashboardService dashboardService;
    private final MetricService metricService;

    @GetMapping("/anomalies")
    @Operation(summary = "Получить аномалии стоимости")
    public Mono<ResponseEntity<List<CostPerformanceDashboardResponse.CostAnomalyDto>>> getAnomalies(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant start,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant end,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant compareStart,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant compareEnd,
            @RequestParam(defaultValue = "day") String granularity,
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) String agentGroup,
            @RequestParam(required = false) String model,
            ServerWebExchange exchange
    ) {
        String requestId = exchange.getRequest().getId();
        log.info("Запрос аномалий AgentOps: requestId={}, start={}, end={}, projectId={}",
                requestId, start, end, projectId);
        return dashboardService.getCostPerformanceDashboard(buildQuery(
                        start, end, compareStart, compareEnd, granularity, projectId, agentGroup, model))
                .map(response -> ResponseEntity.ok(response.costAnomalies()))
                .doOnError(IllegalArgumentException.class, e ->
                {
                    log.warn("Некорректный запрос аномалий AgentOps: requestId={}, причина={}", requestId, e.getMessage());
                    metricService.incrementAgentOpsError("/anomalies", 400);
                })
                .onErrorResume(IllegalArgumentException.class, e ->
                        Mono.just(ResponseEntity.badRequest().<List<CostPerformanceDashboardResponse.CostAnomalyDto>>build()));
    }

    @GetMapping("/recommendations")
    @Operation(summary = "Получить рекомендации по эффективности")
    public Mono<ResponseEntity<List<CostPerformanceDashboardResponse.EfficiencyRecommendationDto>>> getRecommendations(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant start,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant end,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant compareStart,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant compareEnd,
            @RequestParam(defaultValue = "day") String granularity,
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) String agentGroup,
            @RequestParam(required = false) String model,
            ServerWebExchange exchange
    ) {
        String requestId = exchange.getRequest().getId();
        log.info("Запрос рекомендаций AgentOps: requestId={}, start={}, end={}, projectId={}",
                requestId, start, end, projectId);
        return dashboardService.getCostPerformanceDashboard(buildQuery(
                        start, end, compareStart, compareEnd, granularity, projectId, agentGroup, model))
                .map(response -> ResponseEntity.ok(response.efficiencyRecommendations()))
                .doOnError(IllegalArgumentException.class, e ->
                {
                    log.warn("Некорректный запрос рекомендаций AgentOps: requestId={}, причина={}", requestId, e.getMessage());
                    metricService.incrementAgentOpsError("/recommendations", 400);
                })
                .onErrorResume(IllegalArgumentException.class, e -> Mono.just(
                        ResponseEntity.badRequest().<List<CostPerformanceDashboardResponse.EfficiencyRecommendationDto>>build()));
    }

    @GetMapping("/runs")
    @Operation(summary = "Получить запуски агентов для таблицы наблюдаемости")
    public Mono<ResponseEntity<List<CostPerformanceDashboardResponse.AgentRunRowDto>>> getRuns(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant start,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant end,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant compareStart,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant compareEnd,
            @RequestParam(defaultValue = "day") String granularity,
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) String agentGroup,
            @RequestParam(required = false) String model,
            @Parameter(description = "Максимальное количество строк в ответе")
            @RequestParam(defaultValue = "20") int limit,
            ServerWebExchange exchange
    ) {
        String requestId = exchange.getRequest().getId();
        log.info("Запрос запусков AgentOps: requestId={}, start={}, end={}, projectId={}, limit={}",
                requestId, start, end, projectId, limit);
        return dashboardService.getCostPerformanceDashboard(buildQuery(
                        start, end, compareStart, compareEnd, granularity, projectId, agentGroup, model))
                .map(response -> {
                    List<CostPerformanceDashboardResponse.AgentRunRowDto> runs = response.runs();
                    if (runs == null || runs.isEmpty()) {
                        return ResponseEntity.ok(List.<CostPerformanceDashboardResponse.AgentRunRowDto>of());
                    }
                    int boundedLimit = Math.max(1, limit);
                    return ResponseEntity.ok(runs.subList(0, Math.min(boundedLimit, runs.size())));
                })
                .doOnError(IllegalArgumentException.class, e ->
                {
                    log.warn("Некорректный запрос запусков AgentOps: requestId={}, причина={}", requestId, e.getMessage());
                    metricService.incrementAgentOpsError("/runs", 400);
                })
                .onErrorResume(IllegalArgumentException.class, e ->
                        Mono.just(ResponseEntity.badRequest().<List<CostPerformanceDashboardResponse.AgentRunRowDto>>build()));
    }

    @GetMapping("/efficiency-index")
    @Operation(summary = "Получить агрегированный индекс эффективности")
    public Mono<ResponseEntity<CostPerformanceDashboardResponse.EfficiencyIndexDto>> getEfficiencyIndex(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant start,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant end,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant compareStart,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant compareEnd,
            @RequestParam(defaultValue = "day") String granularity,
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) String agentGroup,
            @RequestParam(required = false) String model,
            ServerWebExchange exchange
    ) {
        String requestId = exchange.getRequest().getId();
        log.info("Запрос индекса эффективности AgentOps: requestId={}, start={}, end={}, projectId={}",
                requestId, start, end, projectId);
        return dashboardService.getCostPerformanceDashboard(buildQuery(
                        start, end, compareStart, compareEnd, granularity, projectId, agentGroup, model))
                .map(response -> ResponseEntity.ok(response.efficiencyIndex()))
                .doOnError(IllegalArgumentException.class, e ->
                {
                    log.warn("Некорректный запрос индекса эффективности AgentOps: requestId={}, причина={}", requestId, e.getMessage());
                    metricService.incrementAgentOpsError("/efficiency-index", 400);
                })
                .onErrorResume(IllegalArgumentException.class, e ->
                        Mono.just(ResponseEntity.badRequest().<CostPerformanceDashboardResponse.EfficiencyIndexDto>build()));
    }

    private CostPerformanceQuery buildQuery(
            Instant start,
            Instant end,
            Instant compareStart,
            Instant compareEnd,
            String granularity,
            UUID projectId,
            String agentGroup,
            String model
    ) {
        return CostPerformanceQuery.builder()
                .start(start)
                .end(end)
                .compareStart(compareStart)
                .compareEnd(compareEnd)
                .granularity(granularity)
                .projectId(projectId)
                .agentGroup(agentGroup)
                .model(model)
                .build();
    }
}
