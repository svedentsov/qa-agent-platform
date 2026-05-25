package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.ScenarioBuilderDraftRequest;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioBuilderDraftResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioBuilderEstimateResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioBuilderLaunchResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioBuilderOverviewResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioBuilderPipelineStepResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioBuilderPreviewResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioBuilderRunDiagnosticsResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioBuilderRuntimeIntegrityAuditResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioBuilderSimulationResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioBuilderWorkspaceResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.AgentOpsScenarioBuilderService;
import com.svedentsov.qa.agentops.application.service.AgentOpsScenarioOverviewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agentops/scenario-builder")
@RequiredArgsConstructor
@Tag(name = "AgentOps Scenario Builder", description = "Scenario draft, preview, estimate and launch API")
public class AgentOpsScenarioBuilderController {

    private final AgentOpsScenarioBuilderService scenarioBuilderService;
    private final AgentOpsScenarioOverviewService scenarioOverviewService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping("/workspace")
    @Operation(summary = "Get scenario builder workspace options")
    public Mono<ResponseEntity<ScenarioBuilderWorkspaceResponse>> getWorkspace() {
        return permissionService.require("AGENTOPS_VIEW")
                .then(scenarioBuilderService.getWorkspace())
                .map(ResponseEntity::ok);
    }

    @PostMapping("/drafts")
    @Operation(summary = "Create scenario builder draft")
    public Mono<ResponseEntity<ScenarioBuilderDraftResponse>> createDraft(
            @RequestBody(required = false) ScenarioBuilderDraftRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(Mono.defer(() -> scenarioBuilderService.createDraft(request)))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PutMapping("/drafts/{draftId}")
    @Operation(summary = "Update scenario builder draft")
    public Mono<ResponseEntity<ScenarioBuilderDraftResponse>> updateDraft(
            @PathVariable UUID draftId,
            @RequestBody(required = false) ScenarioBuilderDraftRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(Mono.defer(() -> scenarioBuilderService.updateDraft(draftId, request)))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @GetMapping("/drafts/{draftId}")
    @Operation(summary = "Get scenario builder draft")
    public Mono<ResponseEntity<ScenarioBuilderDraftResponse>> getDraft(@PathVariable UUID draftId) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(scenarioBuilderService.getDraft(draftId))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.notFound().build()));
    }

    @GetMapping("/drafts/{draftId}/overview")
    @Operation(summary = "Get scenario builder right-panel overview by draft")
    public Mono<ResponseEntity<ScenarioBuilderOverviewResponse>> getDraftOverview(@PathVariable UUID draftId) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(scenarioOverviewService.getDraftOverview(draftId))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.notFound().build()));
    }

    @PostMapping("/preview")
    @Operation(summary = "Preview normalized scenario builder parameters")
    public Mono<ResponseEntity<ScenarioBuilderPreviewResponse>> preview(
            @RequestBody(required = false) ScenarioBuilderDraftRequest request
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(Mono.defer(() -> scenarioBuilderService.preview(request)))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/estimate")
    @Operation(
            summary = "Estimate scenario run cost, duration and risks",
            description = "Calculates expected token usage, storage cost, duration and launch risks from the current draft without starting a run."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Estimate was calculated"),
            @ApiResponse(responseCode = "400", description = "Draft payload is invalid")
    })
    public Mono<ResponseEntity<ScenarioBuilderEstimateResponse>> estimate(
            @RequestBody(required = false) ScenarioBuilderDraftRequest request
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(Mono.defer(() -> scenarioBuilderService.estimate(request)))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/simulate")
    @Operation(
            summary = "Simulate scenario launch readiness",
            description = "Runs a preflight simulation for the draft: validates required fields, builds planned pipeline steps, previews runtime settings and returns launch blockers without executing the agent."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Simulation was completed"),
            @ApiResponse(responseCode = "400", description = "Draft payload cannot be simulated")
    })
    public Mono<ResponseEntity<ScenarioBuilderSimulationResponse>> simulate(
            @RequestBody(required = false) ScenarioBuilderDraftRequest request
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(Mono.defer(() -> scenarioBuilderService.simulate(request)))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/launch")
    @Operation(
            summary = "Save and launch scenario builder run",
            description = "Persists the draft, starts a real support-quality evaluation run and stores observable pipeline steps and runtime diagnostics."
    )
    public Mono<ResponseEntity<ScenarioBuilderLaunchResponse>> launch(
            @RequestBody(required = false) ScenarioBuilderDraftRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(Mono.defer(() -> scenarioBuilderService.launch(request)))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @GetMapping("/runs/{runId}/steps")
    @Operation(summary = "Get scenario run pipeline steps")
    public Mono<ResponseEntity<List<ScenarioBuilderPipelineStepResponse>>> getRunSteps(@PathVariable UUID runId) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(scenarioBuilderService.getRunSteps(runId))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.notFound().build()));
    }

    @GetMapping("/runs/{runId}/overview")
    @Operation(summary = "Get scenario builder right-panel overview by run")
    public Mono<ResponseEntity<ScenarioBuilderOverviewResponse>> getRunOverview(@PathVariable UUID runId) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(scenarioOverviewService.getRunOverview(runId))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.notFound().build()));
    }

    @GetMapping(value = "/runs/{runId}/steps/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "Stream scenario run pipeline steps")
    public Flux<ServerSentEvent<List<ScenarioBuilderPipelineStepResponse>>> streamRunSteps(@PathVariable UUID runId) {
        return permissionService.require("AGENTOPS_VIEW")
                .thenMany(scenarioBuilderService.streamRunSteps(runId))
                .map(steps -> ServerSentEvent.builder(steps)
                        .event("pipeline-steps")
                        .build());
    }

    @PostMapping("/runs/{runId}/steps/rebuild")
    @Operation(summary = "Rebuild scenario run pipeline steps from runtime trace events")
    public Mono<ResponseEntity<ScenarioBuilderRunDiagnosticsResponse>> rebuildRunSteps(@PathVariable UUID runId) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(scenarioBuilderService.rebuildRunSteps(runId))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.notFound().build()));
    }

    @GetMapping("/runs/{runId}/diagnostics")
    @Operation(summary = "Get scenario run runtime diagnostics")
    public Mono<ResponseEntity<ScenarioBuilderRunDiagnosticsResponse>> getRunDiagnostics(@PathVariable UUID runId) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(scenarioBuilderService.getRunDiagnostics(runId))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.notFound().build()));
    }

    @GetMapping("/audit/runtime-integrity")
    @Operation(summary = "Audit runtime integrity for recent scenario runs")
    public Mono<ResponseEntity<ScenarioBuilderRuntimeIntegrityAuditResponse>> auditRuntimeIntegrity(
            @RequestParam(required = false) UUID projectId,
            @RequestParam(defaultValue = "20") int limit
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(scenarioBuilderService.auditRuntimeIntegrity(projectId, limit))
                .map(ResponseEntity::ok);
    }
}
