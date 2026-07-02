package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.ScoringSimulationRequest;
import com.svedentsov.qa.agentops.api.dto.request.WhatIfScenarioRequest;
import com.svedentsov.qa.agentops.api.dto.request.WhatIfSimulationRequest;
import com.svedentsov.qa.agentops.api.dto.request.EvaluationModelRequest;
import com.svedentsov.qa.agentops.api.dto.request.EvaluationModelGroupRulesBulkUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.EvaluationModelGroupRulesUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.EvaluationModelRulesBulkUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.EvaluationModelRulesUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.EvaluationModelStarredRequest;
import com.svedentsov.qa.agentops.api.dto.request.EvaluationModelVersionRequest;
import com.svedentsov.qa.agentops.api.dto.request.EvaluationModelVersionUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.ScorecardCalculationRequest;
import com.svedentsov.qa.agentops.api.dto.request.WeightRebalanceRequest;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelVersionCompareResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelSummaryResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelConfigurationResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelGroupRuleResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelHistoryResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelRuleResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelValidationResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelVersionResponse;
import com.svedentsov.qa.agentops.api.dto.response.PolicyPreviewResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScorecardResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.api.dto.response.WhatIfScenarioResponse;
import com.svedentsov.qa.agentops.api.dto.response.WhatIfSimulationResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.EvaluationModelCommandService;
import com.svedentsov.qa.agentops.application.service.EvaluationModelConfigurationService;
import com.svedentsov.qa.agentops.application.service.EvaluationModelHistoryService;
import com.svedentsov.qa.agentops.application.service.EvaluationModelQueryService;
import com.svedentsov.qa.agentops.application.service.EvaluationModelVersionCompareService;
import com.svedentsov.qa.agentops.application.service.PolicyPreviewService;
import com.svedentsov.qa.agentops.application.service.ScorecardService;
import com.svedentsov.qa.agentops.application.service.ScoringSimulationService;
import com.svedentsov.qa.agentops.application.service.WeightRebalanceService;
import com.svedentsov.qa.agentops.application.service.WhatIfScenarioService;
import com.svedentsov.qa.agentops.application.service.WhatIfSimulationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agentops/evaluation-models")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "Модели оценки AgentOps", description = "Поиск моделей оценки и симуляция расчета")
public class EvaluationModelController {

    private final EvaluationModelQueryService queryService;
    private final EvaluationModelConfigurationService configurationService;
    private final EvaluationModelCommandService commandService;
    private final ScoringSimulationService scoringSimulationService;
    private final WhatIfSimulationService whatIfSimulationService;
    private final WhatIfScenarioService whatIfScenarioService;
    private final ScorecardService scorecardService;
    private final EvaluationModelHistoryService historyService;
    private final PolicyPreviewService policyPreviewService;
    private final EvaluationModelVersionCompareService compareService;
    private final WeightRebalanceService weightRebalanceService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping
    @Operation(summary = "Получить модели оценки, доступные проекту")
    public Flux<EvaluationModelSummaryResponse> getModels(
            @Parameter(description = "Необязательный идентификатор проекта. Глобальные модели всегда включаются.")
            @RequestParam(required = false) UUID projectId
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .thenMany(queryService.getModels(projectId));
    }

    @PostMapping
    @Operation(summary = "Создать модель оценки с начальной черновой версией")
    public Mono<ResponseEntity<EvaluationModelSummaryResponse>> createModel(@RequestBody EvaluationModelRequest request) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(commandService.createModel(request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PatchMapping("/{modelId}/starred")
    @Operation(summary = "Обновить признак избранной модели оценки")
    public Mono<ResponseEntity<EvaluationModelSummaryResponse>> updateModelStarred(
            @PathVariable UUID modelId,
            @RequestBody EvaluationModelStarredRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(commandService.updateModelStarred(modelId, request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @GetMapping("/{modelId}/versions")
    @Operation(summary = "Получить версии модели оценки")
    public Flux<EvaluationModelVersionResponse> getVersions(@PathVariable UUID modelId) {
        return permissionService.require("AGENTOPS_VIEW")
                .thenMany(queryService.getVersions(modelId));
    }

    @GetMapping("/versions/{modelVersionId}/rules")
    @Operation(summary = "Получить правила метрик для версии модели оценки")
    public Mono<ResponseEntity<List<EvaluationModelRuleResponse>>> getRules(@PathVariable UUID modelVersionId) {
        return permissionService.require("AGENTOPS_VIEW")
                .thenMany(queryService.getRules(modelVersionId))
                .collectList()
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @GetMapping("/versions/{modelVersionId}/group-rules")
    @Operation(summary = "Получить правила групп метрик для версии модели оценки")
    public Mono<ResponseEntity<List<EvaluationModelGroupRuleResponse>>> getGroupRules(@PathVariable UUID modelVersionId) {
        return permissionService.require("AGENTOPS_VIEW")
                .thenMany(queryService.getGroupRules(modelVersionId))
                .collectList()
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @GetMapping("/versions/{modelVersionId}/configuration")
    @Operation(summary = "Получить полные данные конфигурации версии модели оценки")
    public Mono<ResponseEntity<EvaluationModelConfigurationResponse>> getConfiguration(@PathVariable UUID modelVersionId) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(configurationService.getConfiguration(modelVersionId))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @GetMapping("/versions/{modelVersionId}/history")
    @Operation(summary = "Получить историю валидации, симуляций и аудита для версии модели оценки")
    public Mono<ResponseEntity<EvaluationModelHistoryResponse>> getHistory(
            @PathVariable UUID modelVersionId,
            @RequestParam(defaultValue = "25") int limit
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(historyService.getHistory(modelVersionId, limit))
                .map(ResponseEntity::ok);
    }

    @GetMapping("/versions/{modelVersionId}/policy-preview")
    @Operation(summary = "Предпросмотреть влияние политики на последние оценочные карты")
    public Mono<ResponseEntity<PolicyPreviewResponse>> getPolicyPreview(
            @PathVariable UUID modelVersionId,
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) String agentName,
            @RequestParam(required = false) Integer sampleLimit,
            @RequestParam(required = false) Instant periodStart,
            @RequestParam(required = false) Instant periodEnd,
            @RequestParam(required = false) UUID compareVersionId
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(policyPreviewService.preview(modelVersionId, projectId, agentName, sampleLimit, periodStart, periodEnd, compareVersionId))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @GetMapping("/versions/compare")
    @Operation(summary = "Сравнить две версии модели оценки")
    public Mono<ResponseEntity<EvaluationModelVersionCompareResponse>> compareVersions(
            @RequestParam UUID leftVersionId,
            @RequestParam UUID rightVersionId
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(compareService.compare(leftVersionId, rightVersionId))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/{modelId}/versions")
    @Operation(summary = "Создать черновую версию модели оценки")
    public Mono<ResponseEntity<EvaluationModelVersionResponse>> createVersion(
            @PathVariable UUID modelId,
            @RequestBody EvaluationModelVersionRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(commandService.createVersion(modelId, request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PutMapping("/versions/{modelVersionId}")
    @Operation(summary = "Обновить редактируемые параметры черновой версии модели")
    public Mono<ResponseEntity<EvaluationModelVersionResponse>> updateVersion(
            @PathVariable UUID modelVersionId,
            @RequestBody EvaluationModelVersionUpdateRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(commandService.updateVersion(modelVersionId, request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PutMapping("/versions/{modelVersionId}/rules")
    @Operation(summary = "Заменить правила метрик для черновой версии модели")
    public Mono<ResponseEntity<EvaluationModelValidationResponse>> updateRules(
            @PathVariable UUID modelVersionId,
            @RequestBody EvaluationModelRulesUpdateRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(commandService.updateRules(modelVersionId, request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PutMapping("/versions/{modelVersionId}/group-rules")
    @Operation(summary = "Заменить правила групп метрик для черновой версии модели")
    public Mono<ResponseEntity<EvaluationModelValidationResponse>> updateGroupRules(
            @PathVariable UUID modelVersionId,
            @RequestBody EvaluationModelGroupRulesUpdateRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(commandService.updateGroupRules(modelVersionId, request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PatchMapping("/versions/{modelVersionId}/rules/bulk")
    @Operation(summary = "Массово обновить правила метрик для черновой версии модели")
    public Mono<ResponseEntity<EvaluationModelValidationResponse>> bulkUpdateRules(
            @PathVariable UUID modelVersionId,
            @RequestBody EvaluationModelRulesBulkUpdateRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(commandService.bulkUpdateRules(modelVersionId, request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PatchMapping("/versions/{modelVersionId}/group-rules/bulk")
    @Operation(summary = "Массово обновить правила групп метрик для черновой версии модели")
    public Mono<ResponseEntity<EvaluationModelValidationResponse>> bulkUpdateGroupRules(
            @PathVariable UUID modelVersionId,
            @RequestBody EvaluationModelGroupRulesBulkUpdateRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(commandService.bulkUpdateGroupRules(modelVersionId, request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/versions/{modelVersionId}/rebalance")
    @Operation(summary = "Перебалансировать веса метрик или групп для черновой версии модели")
    public Mono<ResponseEntity<EvaluationModelValidationResponse>> rebalanceWeights(
            @PathVariable UUID modelVersionId,
            @RequestBody(required = false) WeightRebalanceRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(weightRebalanceService.rebalance(modelVersionId, request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/versions/{draftVersionId}/revert-to-source")
    @Operation(summary = "Откатить черновую версию модели оценки к исходной версии")
    public Mono<ResponseEntity<EvaluationModelVersionResponse>> revertToSource(
            @PathVariable UUID draftVersionId,
            @RequestParam(required = false) String requestedBy
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(commandService.revertToSource(draftVersionId, requestedBy))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/versions/{modelVersionId}/validate")
    @Operation(summary = "Проверить версию модели оценки")
    public Mono<ResponseEntity<EvaluationModelValidationResponse>> validate(
            @PathVariable UUID modelVersionId,
            @RequestParam(required = false) String requestedBy
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(commandService.validate(modelVersionId, requestedBy))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/versions/{modelVersionId}/publish")
    @Operation(summary = "Опубликовать корректную версию модели оценки")
    public Mono<ResponseEntity<EvaluationModelVersionResponse>> publish(
            @PathVariable UUID modelVersionId,
            @RequestParam(required = false) String requestedBy
    ) {
        return permissionService.require("AGENTOPS_MODEL_PUBLISH")
                .then(commandService.publish(modelVersionId, requestedBy))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/versions/{modelVersionId}/simulate")
    @Operation(summary = "Симулировать расчет оценки для версии модели")
    public Mono<ResponseEntity<ScoringSimulationResponse>> simulate(
            @PathVariable UUID modelVersionId,
            @RequestBody ScoringSimulationRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(scoringSimulationService.simulate(modelVersionId, request))
                .map(ResponseEntity::ok)
                .doOnError(IllegalArgumentException.class, error ->
                        log.warn("Симуляция расчета оценки AgentOps отклонена: modelVersionId={}, причина={}",
                                modelVersionId, error.getMessage()))
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/versions/{modelVersionId}/what-if")
    @Operation(summary = "Запустить симуляцию «что если» для версии модели с учетом сырых сигналов")
    public Mono<ResponseEntity<WhatIfSimulationResponse>> whatIf(
            @PathVariable UUID modelVersionId,
            @RequestBody WhatIfSimulationRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(whatIfSimulationService.simulate(modelVersionId, request))
                .map(ResponseEntity::ok)
                .doOnError(IllegalArgumentException.class, error ->
                        log.warn("Симуляция «что если» AgentOps отклонена: modelVersionId={}, причина={}",
                                modelVersionId, error.getMessage()))
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/versions/{modelVersionId}/what-if/scenarios")
    @Operation(summary = "Сохранить сценарий «что если» в AgentOps")
    public Mono<ResponseEntity<WhatIfScenarioResponse>> saveWhatIfScenario(
            @PathVariable UUID modelVersionId,
            @RequestBody WhatIfScenarioRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(whatIfScenarioService.save(modelVersionId, request))
                .map(ResponseEntity::ok)
                .doOnError(IllegalArgumentException.class, error ->
                        log.warn("Сценарий «что если» AgentOps отклонен: modelVersionId={}, причина={}",
                                modelVersionId, error.getMessage()))
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @GetMapping("/versions/{modelVersionId}/what-if/scenarios")
    @Operation(summary = "Получить сохраненные сценарии «что если» для версии модели")
    public Flux<WhatIfScenarioResponse> getWhatIfScenarios(
            @PathVariable UUID modelVersionId,
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) String agentName,
            @RequestParam(required = false) String createdBy,
            @RequestParam(defaultValue = "25") int limit
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .thenMany(whatIfScenarioService.list(modelVersionId, projectId, agentName, createdBy, limit));
    }

    @GetMapping("/what-if/scenarios/{scenarioId}")
    @Operation(summary = "Получить сохраненный сценарий «что если»")
    public Mono<ResponseEntity<WhatIfScenarioResponse>> getWhatIfScenario(@PathVariable UUID scenarioId) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(whatIfScenarioService.get(scenarioId))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.notFound().build()));
    }

    @PostMapping("/versions/{modelVersionId}/scorecards")
    @Operation(summary = "Рассчитать и сохранить оценочную карту для версии модели")
    public Mono<ResponseEntity<ScorecardResponse>> calculateScorecard(
            @PathVariable UUID modelVersionId,
            @RequestBody ScorecardCalculationRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(scorecardService.calculateAndSave(modelVersionId, request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }
}
