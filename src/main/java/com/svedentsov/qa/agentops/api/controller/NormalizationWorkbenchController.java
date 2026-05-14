package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.NormalizationWorkbenchSimulationRequest;
import com.svedentsov.qa.agentops.api.dto.request.NormalizationWorkbenchSaveRequest;
import com.svedentsov.qa.agentops.api.dto.response.NormalizationWorkbenchResponse;
import com.svedentsov.qa.agentops.api.dto.response.NormalizationWorkbenchSimulationResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.NormalizationWorkbenchService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agentops/normalization")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "AgentOps Normalization Workbench", description = "Metric normalization inspection and simulation")
public class NormalizationWorkbenchController {

    private final NormalizationWorkbenchService workbenchService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping("/workbench")
    @Operation(summary = "Get metric normalization workbench payload")
    public Mono<ResponseEntity<NormalizationWorkbenchResponse>> getWorkbench(
            @RequestParam(required = false) UUID modelVersionId,
            @RequestParam(required = false) UUID projectId,
            @RequestParam(defaultValue = "30") int distributionDays
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(workbenchService.getWorkbench(modelVersionId, projectId, distributionDays))
                .map(ResponseEntity::ok)
                .doOnError(IllegalArgumentException.class, error ->
                        log.warn("AgentOps normalization workbench rejected: modelVersionId={}, reason={}",
                                modelVersionId, error.getMessage()))
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PutMapping("/workbench")
    @Operation(summary = "Save metric normalization rule settings")
    public Mono<ResponseEntity<NormalizationWorkbenchResponse>> save(
            @RequestBody NormalizationWorkbenchSaveRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(workbenchService.save(request))
                .map(ResponseEntity::ok)
                .doOnError(IllegalArgumentException.class, error ->
                        log.warn("AgentOps normalization save rejected: modelVersionId={}, reason={}",
                                request == null ? null : request.modelVersionId(), error.getMessage()))
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/workbench/simulate")
    @Operation(summary = "Simulate metric normalization values for the workbench")
    public Mono<ResponseEntity<NormalizationWorkbenchSimulationResponse>> simulate(
            @RequestBody NormalizationWorkbenchSimulationRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(workbenchService.simulate(request))
                .map(ResponseEntity::ok)
                .doOnError(IllegalArgumentException.class, error ->
                        log.warn("AgentOps normalization simulation rejected: modelVersionId={}, reason={}",
                                request == null ? null : request.modelVersionId(), error.getMessage()))
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }
}
