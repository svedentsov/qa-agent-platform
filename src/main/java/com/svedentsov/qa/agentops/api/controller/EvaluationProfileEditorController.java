package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.EvaluationProfileDraftSaveRequest;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationProfileEditorWorkspaceResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.EvaluationProfileEditorService;
import com.svedentsov.qa.agentops.application.service.EvaluationProfilePresetService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agentops/evaluation-profile-editor")
@RequiredArgsConstructor
@Tag(name = "AgentOps Evaluation Profile Editor", description = "Aggregated profile editor workspace without file export/import")
public class EvaluationProfileEditorController {

    private final EvaluationProfilePresetService presetService;
    private final EvaluationProfileEditorService editorService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping("/presets")
    @Operation(summary = "Get evaluation profile presets")
    public Flux<EvaluationProfileEditorWorkspaceResponse.ProfilePresetDto> getPresets() {
        return permissionService.require("AGENTOPS_VIEW")
                .thenMany(presetService.getPresets());
    }

    @GetMapping("/workspace")
    @Operation(summary = "Get aggregated evaluation profile editor workspace")
    public Mono<ResponseEntity<EvaluationProfileEditorWorkspaceResponse>> getWorkspace(
            @Parameter(description = "Optional project id for a new profile")
            @RequestParam(required = false) UUID projectId,
            @Parameter(description = "Optional draft or published model version id")
            @RequestParam(required = false) UUID modelVersionId,
            @Parameter(description = "Optional preset code for a new profile workspace")
            @RequestParam(required = false) String presetCode
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(editorService.getWorkspace(projectId, modelVersionId, presetCode))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/drafts")
    @Operation(summary = "Create profile draft from editor payload")
    public Mono<ResponseEntity<EvaluationProfileEditorWorkspaceResponse>> createDraft(
            @RequestBody(required = false) EvaluationProfileDraftSaveRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(editorService.createDraft(request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PutMapping("/drafts/{modelVersionId}")
    @Operation(summary = "Save profile draft editor payload")
    public Mono<ResponseEntity<EvaluationProfileEditorWorkspaceResponse>> saveDraft(
            @PathVariable UUID modelVersionId,
            @RequestBody(required = false) EvaluationProfileDraftSaveRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(editorService.saveDraft(modelVersionId, request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/drafts/{modelVersionId}/apply-preset")
    @Operation(summary = "Apply a profile preset to a draft")
    public Mono<ResponseEntity<EvaluationProfileEditorWorkspaceResponse>> applyPreset(
            @PathVariable UUID modelVersionId,
            @RequestParam String presetCode,
            @RequestParam(required = false) String requestedBy
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(editorService.applyPreset(modelVersionId, presetCode, requestedBy))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/drafts/{modelVersionId}/publish")
    @Operation(summary = "Publish a valid profile draft")
    public Mono<ResponseEntity<EvaluationProfileEditorWorkspaceResponse>> publish(
            @PathVariable UUID modelVersionId,
            @RequestParam(required = false) String requestedBy
    ) {
        return permissionService.require("AGENTOPS_MODEL_PUBLISH")
                .then(editorService.publish(modelVersionId, requestedBy))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }
}
