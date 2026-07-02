package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.DomainManagementDomainRequest;
import com.svedentsov.qa.agentops.api.dto.request.DomainManagementFormulaSettingsRequest;
import com.svedentsov.qa.agentops.api.dto.request.DomainManagementGroupRulesUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.DomainManagementMetricRulesUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.DomainProfileAgentTypesUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.DomainProfileEnvironmentOverrideRequest;
import com.svedentsov.qa.agentops.api.dto.response.DomainManagementMatrixResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelVersionResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.DomainManagementCommandService;
import com.svedentsov.qa.agentops.application.service.DomainManagementMatrixService;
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
@RequestMapping("/api/v1/agentops/domain-management")
@RequiredArgsConstructor
@Tag(name = "Управление доменами AgentOps", description = "Матрица управления доменами по группам метрик")
public class DomainManagementController {

    private final DomainManagementMatrixService matrixService;
    private final DomainManagementCommandService commandService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping("/matrix")
    @Operation(summary = "Получить матрицу управления доменами по группам метрик")
    public Mono<ResponseEntity<DomainManagementMatrixResponse>> getMatrix(
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) String domainCode,
            @RequestParam(required = false) UUID profileId,
            @RequestParam(required = false) String environment,
            @RequestParam(required = false) String query,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "false") boolean conflictsOnly
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(matrixService.getMatrix(projectId, domainCode, profileId, environment, query, status, conflictsOnly))
                .map(ResponseEntity::ok);
    }

    @PostMapping("/domains")
    @Operation(summary = "Создать домен оценки")
    public Mono<ResponseEntity<DomainManagementMatrixResponse>> createDomain(
            @RequestBody DomainManagementDomainRequest request
    ) {
        return permissionService.require("AGENTOPS_MANAGE")
                .then(commandService.createDomain(request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PutMapping("/domains/{domainCode}")
    @Operation(summary = "Обновить домен оценки")
    public Mono<ResponseEntity<DomainManagementMatrixResponse>> updateDomain(
            @PathVariable String domainCode,
            @RequestBody DomainManagementDomainRequest request
    ) {
        return permissionService.require("AGENTOPS_MANAGE")
                .then(commandService.updateDomain(domainCode, request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PutMapping("/profiles/{profileId}/groups")
    @Operation(summary = "Заменить правила групп метрик для доменного профиля")
    public Mono<ResponseEntity<DomainManagementMatrixResponse>> updateProfileGroupRules(
            @PathVariable UUID profileId,
            @RequestBody DomainManagementGroupRulesUpdateRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(commandService.updateProfileGroupRules(profileId, request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PutMapping("/profiles/{profileId}/metrics")
    @Operation(summary = "Заменить правила метрик для доменного профиля")
    public Mono<ResponseEntity<DomainManagementMatrixResponse>> updateProfileMetricRules(
            @PathVariable UUID profileId,
            @RequestBody DomainManagementMetricRulesUpdateRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(commandService.updateProfileMetricRules(profileId, request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PutMapping("/profiles/{profileId}/agent-types")
    @Operation(summary = "Заменить поддерживаемые типы агентов для доменного профиля")
    public Mono<ResponseEntity<DomainManagementMatrixResponse>> updateProfileAgentTypes(
            @PathVariable UUID profileId,
            @RequestBody DomainProfileAgentTypesUpdateRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(commandService.updateProfileAgentTypes(profileId, request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PutMapping("/versions/{modelVersionId}/environment-overrides")
    @Operation(summary = "Создать или обновить переопределение окружения для правила доменного профиля")
    public Mono<ResponseEntity<DomainManagementMatrixResponse>> upsertEnvironmentOverride(
            @PathVariable UUID modelVersionId,
            @RequestBody DomainProfileEnvironmentOverrideRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(commandService.upsertEnvironmentOverride(modelVersionId, request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PutMapping("/versions/{modelVersionId}/formula-settings")
    @Operation(summary = "Обновить формулу и пороги вердикта для черновой версии модели")
    public Mono<ResponseEntity<EvaluationModelVersionResponse>> updateFormulaSettings(
            @PathVariable UUID modelVersionId,
            @RequestBody DomainManagementFormulaSettingsRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(commandService.updateFormulaSettings(modelVersionId, request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }
}
