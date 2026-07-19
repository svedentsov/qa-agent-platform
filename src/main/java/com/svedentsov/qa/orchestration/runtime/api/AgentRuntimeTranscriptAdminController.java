package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeRecoveryOutcome;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeTranscriptOperations;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/orchestrator/agent-runtime/native-transcript")
@RequiredArgsConstructor
@Tag(name = "Agent Runtime Native Transcript", description = "Durable loop recovery diagnostics")
public class AgentRuntimeTranscriptAdminController {

    static final String VIEW_PERMISSION = "AGENTOPS_VIEW";
    static final String ADMIN_PERMISSION = "AGENTOPS_MANAGE";

    private final AgentRuntimeTranscriptOperations operations;
    private final AgentOpsPermissionService permissionService;

    @GetMapping
    @Operation(summary = "Read sanitized durable transcript status counters")
    public Mono<Map<String, Object>> diagnostics() {
        return permissionService.require(VIEW_PERMISSION)
                .then(Mono.defer(operations::diagnostics));
    }

    @PostMapping("/recover/{runId}")
    @Operation(summary = "Claim and safely recover one interrupted native run")
    public Mono<AgentRuntimeRecoveryOutcome> recover(@PathVariable UUID runId) {
        return permissionService.require(ADMIN_PERMISSION)
                .then(Mono.defer(() -> operations.recoverOne(runId, "manual-api")));
    }

    @PostMapping("/recover")
    @Operation(summary = "Run one bounded safe recovery batch")
    public Mono<List<AgentRuntimeRecoveryOutcome>> recoverBatch() {
        return permissionService.require(ADMIN_PERMISSION)
                .thenMany(operations.recoverBatch("manual-api-batch"))
                .collectList();
    }
}
