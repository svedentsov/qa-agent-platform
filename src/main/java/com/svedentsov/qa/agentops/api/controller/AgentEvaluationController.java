package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.AgentEvaluationOverviewResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.AgentEvaluationOverviewService;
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
@RequestMapping("/api/v1/agentops/agents")
@RequiredArgsConstructor
@Tag(name = "AgentOps Agent Evaluation", description = "Agent score and verdict overview")
public class AgentEvaluationController {

    private final AgentEvaluationOverviewService overviewService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping("/evaluation-overview")
    @Operation(summary = "Get agent evaluation overview")
    public Mono<AgentEvaluationOverviewResponse> getOverview(
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) UUID modelVersionId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant start,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant end,
            @RequestParam(required = false) String verdict,
            @RequestParam(required = false) String agentLevel,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(defaultValue = "50") int limit
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(overviewService.getOverview(projectId, modelVersionId, start, end, verdict, agentLevel, offset, limit));
    }
}
