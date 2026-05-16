package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.EvaluationProfileComparisonResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.EvaluationProfileComparisonService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agentops/evaluation-profiles")
@RequiredArgsConstructor
@Tag(name = "AgentOps Evaluation Profiles", description = "Profile comparison for AgentOps evaluation policies")
public class EvaluationProfileComparisonController {

    private final EvaluationProfileComparisonService comparisonService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping("/compare")
    @Operation(summary = "Compare 2-3 evaluation profiles and optionally recalculate one run")
    public Mono<ResponseEntity<EvaluationProfileComparisonResponse>> compareProfiles(
            @Parameter(description = "Optional project id for run lookup and project-specific models.")
            @RequestParam(required = false) UUID projectId,
            @Parameter(description = "Selected evaluation model version ids. Pass the parameter 2-3 times.")
            @RequestParam List<UUID> modelVersionIds,
            @Parameter(description = "Baseline version id. Defaults to the first selected version.")
            @RequestParam(required = false) UUID baselineModelVersionId,
            @Parameter(description = "Optional run id for profile score recalculation.")
            @RequestParam(required = false) UUID runId,
            @Parameter(description = "Optional environment override code.")
            @RequestParam(required = false) String environment,
            @Parameter(description = "Show only rows whose values differ.")
            @RequestParam(defaultValue = "false") boolean differencesOnly,
            @Parameter(description = "Allow archived profiles in comparison.")
            @RequestParam(defaultValue = "false") boolean includeInactive
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(comparisonService.compare(
                        projectId,
                        modelVersionIds,
                        baselineModelVersionId,
                        runId,
                        environment,
                        differencesOnly,
                        includeInactive
                ))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }
}
