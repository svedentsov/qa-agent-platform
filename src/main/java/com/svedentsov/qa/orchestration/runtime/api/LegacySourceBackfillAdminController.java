package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.LegacySourceBackfillDiagnostics;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.LegacySourceBackfillExecution;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.LegacySourceBackfillOperations;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/api/v1/orchestrator/agent-runtime/source-backfill")
@RequiredArgsConstructor
@Tag(name = "Agent Runtime Source Backfill", description = "Safe operations for legacy Source Registry migration")
public class LegacySourceBackfillAdminController {

    static final String VIEW_PERMISSION = "AGENTOPS_SOURCE_HEALTH_VIEW";
    static final String ADMIN_PERMISSION = "AGENTOPS_SOURCE_HEALTH_ADMIN";

    private final LegacySourceBackfillOperations operationsService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping
    @Operation(summary = "Read sanitized legacy source backfill diagnostics")
    public Mono<LegacySourceBackfillDiagnostics> status() {
        return permissionService.require(VIEW_PERMISSION)
                .then(Mono.defer(operationsService::status));
    }

    @PostMapping("/run")
    @Operation(summary = "Run a bounded legacy source backfill invocation")
    public Mono<LegacySourceBackfillExecution> run() {
        return permissionService.require(ADMIN_PERMISSION)
                .then(Mono.defer(operationsService::triggerManual));
    }
}
