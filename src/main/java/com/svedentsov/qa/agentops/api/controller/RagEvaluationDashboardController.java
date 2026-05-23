package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.RagEvaluationDashboardRequest;
import com.svedentsov.qa.agentops.api.dto.response.RagEvaluationDashboardResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.RagEvaluationDashboardService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agentops")
@RequiredArgsConstructor
@Tag(name = "AgentOps RAG Evaluation", description = "RAG agent evaluation dashboard")
public class RagEvaluationDashboardController {

    private final RagEvaluationDashboardService service;
    private final AgentOpsPermissionService permissionService;

    @GetMapping("/rag-evaluation")
    @Operation(summary = "Get RAG evaluation dashboard data")
    public Mono<ResponseEntity<RagEvaluationDashboardResponse>> getDashboard(
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) String agentName,
            @RequestParam(required = false) UUID modelVersionId,
            @RequestParam(required = false) String environment,
            @RequestParam(required = false) String scenarioPackageCode,
            @RequestParam(required = false) String segment,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant start,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant end,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant compareStart,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant compareEnd,
            @RequestParam(required = false) UUID selectedRunId,
            @RequestParam(required = false) String selectedMetricCode,
            @RequestParam(required = false) String selectedScenarioCode
    ) {
        RagEvaluationDashboardRequest request = new RagEvaluationDashboardRequest(
                projectId,
                agentName,
                modelVersionId,
                environment,
                scenarioPackageCode,
                segment,
                start,
                end,
                compareStart,
                compareEnd,
                selectedRunId,
                selectedMetricCode,
                selectedScenarioCode
        );
        return permissionService.require("AGENTOPS_VIEW")
                .then(service.getDashboard(request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }
}
