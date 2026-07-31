package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.AgentOpsAlertActionRequest;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsEvaluationAlertsDashboardResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsEvaluationAlertsDashboardService;
import com.svedentsov.qa.agentops.application.service.AgentOpsIncidentService;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.AgentOpsProjectScopeAuthorizer;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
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

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agentops/evaluation-alerts")
@RequiredArgsConstructor
@Tag(name = "AgentOps: оповещения об оценках", description = "Операционный экран оповещений об оценках ИИ-агентов")
public class AgentOpsEvaluationAlertsDashboardController {

    private final AgentOpsEvaluationAlertsDashboardService dashboardService;
    private final AgentOpsIncidentService incidentService;
    private final AgentOpsPermissionService permissionService;
    private final AgentOpsProjectScopeAuthorizer projectScopeAuthorizer;

    @GetMapping("/dashboard")
    @Operation(summary = "Получить операционный экран оповещений об оценках")
    public Mono<AgentOpsEvaluationAlertsDashboardResponse> getDashboard(
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) UUID modelVersionId,
            @RequestParam(required = false) String period,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime periodStart,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime periodEnd,
            @RequestParam(required = false) String severity,
            @RequestParam(required = false) String domain,
            @RequestParam(required = false) String agentName,
            @RequestParam(required = false) String environment,
            @RequestParam(required = false) String scenarioPackageCode,
            @RequestParam(required = false) String escalationStage,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String responsible,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(defaultValue = "25") int limit
    ) {
        Mono<Void> access = projectId == null
                ? permissionService.require("AGENTOPS_VIEW")
                : projectScopeAuthorizer.requireProjectAccess(projectId);
        return access
                .then(dashboardService.getDashboard(
                        projectId,
                        modelVersionId,
                        period,
                        periodStart,
                        periodEnd,
                        severity,
                        domain,
                        agentName,
                        environment,
                        scenarioPackageCode,
                        escalationStage,
                        status,
                        responsible,
                        offset,
                        limit
                ));
    }

    @PostMapping("/alerts/{alertId}/incident")
    @Operation(summary = "Создать или получить инцидент по оповещению")
    public Mono<AgentOpsEvaluationAlertsDashboardResponse.IncidentDto> createIncident(
            @PathVariable UUID alertId,
            @RequestBody(required = false) AgentOpsAlertActionRequest request
    ) {
        return permissionService.require("AGENTOPS_MANAGE")
                .then(incidentService.createFromAlert(alertId, request == null
                        ? AgentOpsAlertActionRequest.builder().build()
                        : request));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> handleBadRequest(IllegalArgumentException exception) {
        return Map.of(
                "error", "evaluation_alerts_dashboard_request_invalid",
                "message", exception.getMessage()
        );
    }
}
