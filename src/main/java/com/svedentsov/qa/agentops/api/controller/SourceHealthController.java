package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.SourceHealthResponse;
import com.svedentsov.qa.agentops.application.query.SourceHealthQuery;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.SourceHealthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agentops/source-health")
@RequiredArgsConstructor
@Tag(name = "Здоровье источников AgentOps", description = "Здоровье источников сигналов и события качества")
public class SourceHealthController {

    private final SourceHealthService sourceHealthService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping
    @Operation(summary = "Получить панель здоровья источников")
    public Mono<SourceHealthResponse> getDashboard(
            @RequestParam(required = false) UUID sourceId,
            @RequestParam(defaultValue = "true") boolean openOnly,
            @RequestParam(defaultValue = "25") int limit,
            @RequestParam(required = false) String environment,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime periodStart,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime periodEnd,
            @RequestParam(required = false) String domain,
            @RequestParam(required = false) String riskLevel,
            @RequestParam(defaultValue = "false") boolean problemOnly
    ) {
        return permissionService.require("AGENTOPS_SOURCE_HEALTH_VIEW")
                .then(sourceHealthService.getDashboard(new SourceHealthQuery(
                        sourceId,
                        openOnly,
                        limit,
                        environment,
                        periodStart,
                        periodEnd,
                        domain,
                        riskLevel,
                        problemOnly
                )));
    }

    @PostMapping("/recalculate")
    @Operation(summary = "Пересчитать снимки здоровья источников")
    public Mono<Integer> recalculate() {
        return permissionService.require("AGENTOPS_SOURCE_HEALTH_ADMIN")
                .then(sourceHealthService.recalculateSnapshots());
    }
}
