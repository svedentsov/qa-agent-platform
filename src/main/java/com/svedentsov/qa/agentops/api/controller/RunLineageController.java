package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.RunLineageResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.RunLineageService;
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
@Tag(name = "Трассируемость запусков AgentOps", description = "Трассировка сигналов, метрик, балла и вердикта запуска AgentOps")
public class RunLineageController {

    private final RunLineageService runLineageService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping("/{runId}/lineage")
    @Operation(summary = "Получить трассируемость запуска AgentOps")
    public Mono<RunLineageResponse> getRunLineage(
            @PathVariable UUID runId,
            @RequestParam(required = false) UUID modelVersionId,
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) String selectedSignalCode,
            @RequestParam(required = false) String selectedMetricCode
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(runLineageService.getRunLineage(
                        runId,
                        modelVersionId,
                        projectId,
                        selectedSignalCode,
                        selectedMetricCode
                ));
    }
}
