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
@Tag(name = "Наблюдаемость AgentOps", description = "API для панелей наблюдаемости стоимости и производительности")
public class ObservabilityController {

    private final ObservabilityDashboardService dashboardService;
    private final MetricService metricService;

    @GetMapping("/cost-performance")
    @Operation(summary = "Получить агрегированную панель наблюдаемости стоимости и производительности")
    public Mono<ResponseEntity<CostPerformanceDashboardResponse>> getCostPerformance(
            @Parameter(description = "Начало периода")
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant start,
            @Parameter(description = "Конец периода")
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant end,
            @Parameter(description = "Начало периода сравнения")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant compareStart,
            @Parameter(description = "Конец периода сравнения")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant compareEnd,
            @Parameter(description = "Детализация: час|день|неделя")
            @RequestParam(defaultValue = "day") String granularity,
            @Parameter(description = "Идентификатор проекта")
            @RequestParam(required = false) UUID projectId,
            @Parameter(description = "Фильтр группы агентов")
            @RequestParam(required = false) String agentGroup,
            @Parameter(description = "Фильтр модели")
            @RequestParam(required = false) String model,
            @Parameter(description = "Предметная область данных")
            @RequestParam(required = false) String scope,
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
                .scope(scope)
                .build();

        log.info("Запрос стоимости и производительности AgentOps: requestId={}, start={}, end={}, projectId={}, granularity={}",
                requestId, start, end, projectId, granularity);

        return dashboardService.getCostPerformanceDashboard(query)
                .map(ResponseEntity::ok)
                .doOnError(IllegalArgumentException.class, e ->
                {
                    log.warn("Некорректный запрос стоимости и производительности AgentOps: requestId={}, причина={}", requestId, e.getMessage());
                    metricService.incrementAgentOpsError("/cost-performance", 400);
                })
                .onErrorResume(IllegalArgumentException.class, e -> Mono.just(ResponseEntity.badRequest().build()));
    }
}
