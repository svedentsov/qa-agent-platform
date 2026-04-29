package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.RunInspectorResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.RunInspectorService;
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
@Tag(name = "Инспектор запусков AgentOps", description = "Операционная диагностика запусков AgentOps")
public class RunInspectorController {

    private final RunInspectorService runInspectorService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping("/{runId}/inspector")
    @Operation(summary = "Получить инспектор запуска AgentOps")
    public Mono<RunInspectorResponse> getRunInspector(
            @PathVariable UUID runId,
            @RequestParam(required = false) UUID modelVersionId,
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) String selectedSignalCode,
            @RequestParam(required = false) String selectedMetricCode,
            @RequestParam(defaultValue = "false") boolean includeTracePayload
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(runInspectorService.getRunInspector(
                        runId,
                        modelVersionId,
                        projectId,
                        selectedSignalCode,
                        selectedMetricCode,
                        includeTracePayload
                ));
    }
}
