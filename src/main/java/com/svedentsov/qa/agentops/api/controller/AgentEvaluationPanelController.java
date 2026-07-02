package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.AgentEvaluationPanelResponse;
import com.svedentsov.qa.agentops.application.service.AgentEvaluationPanelService;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agentops/runs")
@RequiredArgsConstructor
@Tag(name = "Панель оценки AgentOps", description = "Агрегированная рабочая область оценки агента")
public class AgentEvaluationPanelController {

    private final AgentEvaluationPanelService panelService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping("/{runId}/evaluation-panel")
    @Operation(summary = "Получить агрегированную панель оценки агента для запуска")
    public Mono<AgentEvaluationPanelResponse> getPanel(
            @PathVariable UUID runId,
            @RequestParam(required = false) UUID modelVersionId,
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant start,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant end,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant compareStart,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant compareEnd,
            @RequestParam(required = false) String selectedSignalCode,
            @RequestParam(required = false) String selectedMetricCode,
            @RequestParam(defaultValue = "false") boolean includeTracePayload
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(panelService.getPanel(
                        runId,
                        modelVersionId,
                        projectId,
                        start,
                        end,
                        compareStart,
                        compareEnd,
                        selectedSignalCode,
                        selectedMetricCode,
                        includeTracePayload
                ));
    }
}
