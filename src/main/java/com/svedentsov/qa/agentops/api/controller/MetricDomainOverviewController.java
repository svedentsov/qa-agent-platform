package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.ScoringSimulationRequest;
import com.svedentsov.qa.agentops.api.dto.response.MetricDomainOverviewResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.MetricDomainOverviewService;
import com.svedentsov.qa.agentops.application.service.MetricDomainSimulationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agentops/metric-domains")
@RequiredArgsConstructor
@Tag(name = "Домены метрик AgentOps", description = "Обзор каталога доменов метрик для экранов управления")
public class MetricDomainOverviewController {

    private final MetricDomainOverviewService overviewService;
    private final MetricDomainSimulationService simulationService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping
    @Operation(summary = "Получить обзор каталога доменов метрик")
    public Mono<ResponseEntity<MetricDomainOverviewResponse>> getOverview(
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) String domainCode,
            @RequestParam(required = false) String query,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String profileKind,
            @RequestParam(required = false) String environment,
            @RequestParam(required = false) Integer offset,
            @RequestParam(required = false) Integer limit
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(overviewService.getOverview(projectId, domainCode, query, status, type, profileKind, environment, offset, limit))
                .map(ResponseEntity::ok);
    }

    @PostMapping("/{domainCode}/simulate")
    @Operation(summary = "Запустить симуляцию расчета оценки домена метрик")
    public Mono<ResponseEntity<ScoringSimulationResponse>> simulateDomain(
            @PathVariable String domainCode,
            @RequestBody(required = false) ScoringSimulationRequest request
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(simulationService.simulate(domainCode, request))
                .map(ResponseEntity::ok);
    }
}
