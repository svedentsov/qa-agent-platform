package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.MetricRelationsResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.MetricRelationsService;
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
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agentops/metric-relations")
@RequiredArgsConstructor
@Tag(name = "AgentOps Metric Relations", description = "Metric dependency graph and relation matrix")
public class MetricRelationsController {

    private final MetricRelationsService metricRelationsService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping
    @Operation(summary = "Get AgentOps metric relation graph")
    public Mono<MetricRelationsResponse> getMetricRelations(
            @RequestParam(required = false) UUID modelVersionId,
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) String agentName,
            @RequestParam(required = false) String agentLevel,
            @RequestParam(required = false) String domain,
            @RequestParam(required = false) String relationType,
            @RequestParam(required = false) String influenceType,
            @RequestParam(required = false) Boolean criticalOnly,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant start,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant end,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant compareStart,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant compareEnd,
            @RequestParam(required = false) String selectedSourceMetricCode,
            @RequestParam(required = false) String selectedTargetMetricCode
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(metricRelationsService.getMetricRelations(
                        modelVersionId,
                        projectId,
                        agentName,
                        agentLevel,
                        domain,
                        relationType,
                        influenceType,
                        criticalOnly,
                        start,
                        end,
                        compareStart,
                        compareEnd,
                        selectedSourceMetricCode,
                        selectedTargetMetricCode
                ));
    }
}
