package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.MetricsHubResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.MetricsHubService;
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
@RequestMapping("/api/v1/agentops/metrics-hub")
@RequiredArgsConstructor
@Tag(name = "Центр метрик AgentOps", description = "Центр метрик на основе оценочных карт")
public class MetricsHubController {

    private final MetricsHubService metricsHubService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping
    @Operation(summary = "Получить центр метрик оценочных карт")
    public Mono<MetricsHubResponse> getMetricsHub(
            @RequestParam(required = false) UUID modelVersionId,
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) String agentName,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant start,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant end,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant compareStart,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant compareEnd,
            @RequestParam(required = false) UUID compareModelVersionId,
            @RequestParam(defaultValue = "true") boolean useCache
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(metricsHubService.getMetricsHub(
                        modelVersionId,
                        projectId,
                        agentName,
                        start,
                        end,
                        compareStart,
                        compareEnd,
                        compareModelVersionId,
                        useCache
                ));
    }
}
