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
@Tag(name = "Редактор профиля оценки AgentOps", description = "Агрегированная рабочая область редактора профилей без экспорта и импорта файлов")
public class EvaluationProfileEditorController {

    private final EvaluationProfilePresetService presetService;
    private final EvaluationProfileEditorService editorService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping("/presets")
    @Operation(summary = "Получить пресеты профилей оценки")
    public Flux<EvaluationProfileEditorWorkspaceResponse.ProfilePresetDto> getPresets() {
        return permissionService.require("AGENTOPS_VIEW")
                .thenMany(presetService.getPresets());
    }

    @GetMapping("/workspace")
    @Operation(summary = "Получить агрегированную рабочую область редактора профиля оценки")
    public Mono<ResponseEntity<EvaluationProfileEditorWorkspaceResponse>> getWorkspace(
            @Parameter(description = "Необязательный идентификатор проекта для нового профиля")
            @RequestParam(required = false) UUID projectId,
            @Parameter(description = "Необязательный идентификатор черновой или опубликованной версии модели")
            @RequestParam(required = false) UUID modelVersionId,
            @Parameter(description = "Необязательный код пресета для рабочей области нового профиля")
            @RequestParam(required = false) String presetCode
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(editorService.getWorkspace(projectId, modelVersionId, presetCode))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/drafts")
    @Operation(summary = "Создать черновик профиля из данных редактора")
    public Mono<ResponseEntity<EvaluationProfileEditorWorkspaceResponse>> createDraft(
            @RequestBody(required = false) EvaluationProfileDraftSaveRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(editorService.createDraft(request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PutMapping("/drafts/{modelVersionId}")
    @Operation(summary = "Сохранить данные редактора черновика профиля")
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
    @Operation(summary = "Применить пресет профиля к черновику")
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
    @Operation(summary = "Опубликовать корректный черновик профиля")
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
