package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.SecurityComplianceDashboardResponse;
import com.svedentsov.qa.agentops.application.query.SecurityComplianceDashboardQuery;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.SecurityComplianceDashboardService;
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
@RequestMapping("/api/v1/agentops/compliance")
@RequiredArgsConstructor
@Tag(name = "Безопасность и соответствие AgentOps", description = "Дашборд безопасности и соответствия для ИИ-агентов")
public class SecurityComplianceDashboardController {

    private final SecurityComplianceDashboardService dashboardService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping("/dashboard")
    @Operation(summary = "Получить дашборд безопасности и соответствия AgentOps")
    public Mono<SecurityComplianceDashboardResponse> getDashboard(
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) UUID modelVersionId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant start,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant end,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant compareStart,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant compareEnd,
            @RequestParam(required = false) String environment,
            @RequestParam(required = false) String agentLevel,
            @RequestParam(required = false) String agentName,
            @RequestParam(defaultValue = "5000") int limit
    ) {
        SecurityComplianceDashboardQuery query = new SecurityComplianceDashboardQuery(
                projectId,
                modelVersionId,
                start,
                end,
                compareStart,
                compareEnd,
                environment,
                agentLevel,
                agentName,
                limit
        );
        return permissionService.require("AGENTOPS_VIEW")
                .then(dashboardService.getDashboard(query));
    }
}
