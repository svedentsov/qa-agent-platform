package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.RunReviewDetailsResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.RunReviewDetailsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agentops/runs")
@RequiredArgsConstructor
@Tag(name = "Детали ревью запуска AgentOps", description = "Детальная рабочая область QA-ревью одного запуска AgentOps")
public class RunReviewDetailsController {

    private final RunReviewDetailsService reviewDetailsService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping("/{runId}/review-details")
    @Operation(summary = "Получить детальные данные ревью запуска AgentOps")
    public Mono<RunReviewDetailsResponse> getReviewDetails(
            @PathVariable UUID runId,
            @RequestParam(required = false) UUID modelVersionId,
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) String selectedMetricCode,
            @RequestParam(required = false) String selectedSignalCode,
            @RequestParam(defaultValue = "false") boolean includeTracePayload
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(reviewDetailsService.getRunReviewDetails(
                        runId,
                        modelVersionId,
                        projectId,
                        selectedMetricCode,
                        selectedSignalCode,
                        includeTracePayload
                ));
    }
}
