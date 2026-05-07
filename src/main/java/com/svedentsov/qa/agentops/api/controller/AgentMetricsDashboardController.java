package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.AgentMetricsEvaluationRunRequest;
import com.svedentsov.qa.agentops.api.dto.response.AgentMetricsDashboardResponse;
import com.svedentsov.qa.agentops.api.dto.response.AgentMetricsEvaluationRunResponse;
import com.svedentsov.qa.agentops.application.service.AgentMetricsDashboardService;
import com.svedentsov.qa.agentops.application.service.AgentMetricsEvaluationRunService;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agentops/agents")
@RequiredArgsConstructor
@Tag(name = "AgentOps Agent Metrics", description = "Agent metrics dashboard")
public class AgentMetricsDashboardController {

    private final AgentMetricsDashboardService dashboardService;
    private final AgentMetricsEvaluationRunService evaluationRunService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping("/metrics-dashboard")
    @Operation(summary = "Get agent metrics dashboard")
    public Mono<AgentMetricsDashboardResponse> getDashboard(
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) UUID modelVersionId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant start,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant end,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant compareStart,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant compareEnd,
            @RequestParam(required = false) String agentLevel,
            @RequestParam(required = false) String verdict,
            @RequestParam(required = false) String agentName,
            @RequestParam(defaultValue = "lastRunAt") String sortBy,
            @RequestParam(defaultValue = "desc") String sortDirection,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(defaultValue = "50") int limit
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(dashboardService.getDashboard(
                        projectId,
                        modelVersionId,
                        start,
                        end,
                        compareStart,
                        compareEnd,
                        agentLevel,
                        verdict,
                        agentName,
                        sortBy,
                        sortDirection,
                        offset,
                        limit
                ));
    }

    @PostMapping("/metrics-dashboard/evaluation-runs")
    @Operation(summary = "Start evaluation runs from agent metrics dashboard context")
    public Mono<ResponseEntity<AgentMetricsEvaluationRunResponse>> startEvaluationRuns(
            @RequestBody(required = false) AgentMetricsEvaluationRunRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(Mono.defer(() -> evaluationRunService.startFromDashboard(request)))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }
}
