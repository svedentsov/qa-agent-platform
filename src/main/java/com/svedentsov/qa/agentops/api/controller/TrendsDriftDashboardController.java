package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.TrendsDriftDashboardResponse;
import com.svedentsov.qa.agentops.application.query.TrendsDriftDashboardQuery;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.TrendsDriftDashboardService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agentops/agents")
@RequiredArgsConstructor
@Tag(name = "Тренды и дрифт AgentOps", description = "Панель трендов и дрифта агентов")
public class TrendsDriftDashboardController {

    private final TrendsDriftDashboardService dashboardService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping("/trends-drift-dashboard")
    @Operation(summary = "Получить панель трендов и дрифта агента")
    public Mono<TrendsDriftDashboardResponse> getDashboard(
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) UUID modelVersionId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant start,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant end,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant compareStart,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant compareEnd,
            @RequestParam(required = false) String agentName,
            @RequestParam(required = false) String agentLevel,
            @RequestParam(required = false) List<String> metricCodes,
            @RequestParam(required = false) String severity,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "agent") String groupBy,
            @RequestParam(defaultValue = "day") String interval,
            @RequestParam(required = false) String selectedMetricCode,
            @RequestParam(required = false) String selectedAgentName,
            @RequestParam(defaultValue = "severity") String sortBy,
            @RequestParam(defaultValue = "desc") String sortDirection,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(defaultValue = "50") int limit
    ) {
        TrendsDriftDashboardQuery query = new TrendsDriftDashboardQuery(
                projectId,
                modelVersionId,
                start,
                end,
                compareStart,
                compareEnd,
                agentName,
                agentLevel,
                metricCodes,
                severity,
                status,
                groupBy,
                interval,
                selectedMetricCode,
                selectedAgentName,
                sortBy,
                sortDirection,
                offset,
                limit
        );
        return permissionService.require("AGENTOPS_VIEW")
                .then(dashboardService.getDashboard(query));
    }
}
