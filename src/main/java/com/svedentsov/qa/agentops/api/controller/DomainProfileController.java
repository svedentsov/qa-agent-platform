package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.DomainProfileAgentTypesUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.DomainProfileCreateRequest;
import com.svedentsov.qa.agentops.api.dto.request.DomainProfileEnvironmentOverrideRequest;
import com.svedentsov.qa.agentops.api.dto.response.DomainProfilesWorkspaceResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.DomainProfileCommandService;
import com.svedentsov.qa.agentops.application.service.DomainProfileQueryService;
import io.swagger.v3.oas.annotations.Operation;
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
import reactor.core.publisher.Mono;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agentops/domain-profiles")
@RequiredArgsConstructor
@Tag(name = "Доменные профили AgentOps", description = "Рабочая область доменов и профилей для моделей оценки AgentOps")
public class DomainProfileController {

    private final DomainProfileQueryService queryService;
    private final DomainProfileCommandService commandService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping("/workspace")
    @Operation(summary = "Получить рабочую область доменных профилей")
    public Mono<ResponseEntity<DomainProfilesWorkspaceResponse>> getWorkspace(
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) String domainCode,
            @RequestParam(required = false) UUID profileId,
            @RequestParam(required = false) String environment
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(queryService.getWorkspace(projectId, domainCode, profileId, environment))
                .map(ResponseEntity::ok);
    }

    @PostMapping
    @Operation(summary = "Создать доменный профиль оценки")
    public Mono<ResponseEntity<DomainProfilesWorkspaceResponse>> createProfile(@RequestBody DomainProfileCreateRequest request) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(commandService.createProfile(request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PutMapping("/{modelId}/agent-types")
    @Operation(summary = "Заменить поддерживаемые типы агентов для профиля")
    public Mono<ResponseEntity<DomainProfilesWorkspaceResponse>> updateAgentTypes(
            @PathVariable UUID modelId,
            @RequestBody DomainProfileAgentTypesUpdateRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(commandService.updateAgentTypes(modelId, request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PutMapping("/versions/{modelVersionId}/environment-overrides")
    @Operation(summary = "Создать или обновить переопределение правила для окружения")
    public Mono<ResponseEntity<DomainProfilesWorkspaceResponse>> upsertEnvironmentOverride(
            @PathVariable UUID modelVersionId,
            @RequestBody DomainProfileEnvironmentOverrideRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(commandService.upsertEnvironmentOverride(modelVersionId, request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }
}
