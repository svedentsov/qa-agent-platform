package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.EvaluationModelGroupRulesUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.EvaluationModelRequest;
import com.svedentsov.qa.agentops.api.dto.request.EvaluationModelRulesUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.EvaluationModelVersionUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.EvaluationProfileDraftSaveRequest;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelGroupRuleResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelRuleResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelValidationResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationProfileEditorWorkspaceResponse;
import com.svedentsov.qa.agentops.api.dto.response.PolicyPreviewResponse;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModel;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationProfilePreset;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationProfileScenarioPackage;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationProfileScenarioPackageRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricGroup;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricGroupRepository;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsScenarioPackage;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsScenarioPackageRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class EvaluationProfileEditorService {

    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);

    private final AgentOpsEvaluationModelRepository modelRepository;
    private final AgentOpsEvaluationModelVersionRepository versionRepository;
    private final AgentOpsEvaluationProfileScenarioPackageRepository profileScenarioPackageRepository;
    private final AgentOpsMetricDefinitionRepository metricDefinitionRepository;
    private final AgentOpsMetricGroupRepository metricGroupRepository;
    private final AgentOpsScenarioPackageRepository scenarioPackageRepository;
    private final EvaluationProfilePresetService presetService;
    private final EvaluationModelCommandService commandService;
    private final EvaluationModelQueryService queryService;
    private final EvaluationModelValidationService validationService;
    private final PolicyPreviewService policyPreviewService;
    private final AgentOpsActorResolver actorResolver;
    private final AgentOpsAuditService auditService;
    private final AgentOpsJsonService jsonService;
    private final ScoreVerdictThresholdService verdictThresholdService;
    private final ScoringSettingsResolver scoringSettingsResolver;

    @Value("${agentops.scoring.default-formula}")
    private String defaultScoringFormula;

    @Value("${agentops.scoring.default-pass-threshold}")
    private BigDecimal defaultPassThreshold;

    @Value("${agentops.scoring.default-warn-threshold}")
    private BigDecimal defaultWarnThreshold;

    @Value("${agentops.scoring.default-fail-threshold}")
    private BigDecimal defaultFailThreshold;

    @Value("${agentops.evaluation-profile-editor.default-metric-limit:5}")
    private int defaultMetricLimit;

    public Mono<EvaluationProfileEditorWorkspaceResponse> getWorkspace(
            UUID projectId,
            UUID modelVersionId,
            String presetCode
    ) {
        Mono<List<EvaluationProfileEditorWorkspaceResponse.ProfilePresetDto>> presetsMono = presetService.getPresets().collectList();
        if (modelVersionId == null) {
            return presetsMono.zipWith(presetService.resolvePreset(presetCode))
                    .flatMap(tuple -> buildTransientWorkspace(projectId, tuple.getT1(), tuple.getT2()));
        }
        return presetsMono.flatMap(presets -> buildPersistedWorkspace(modelVersionId, presets));
    }

    public Mono<EvaluationProfileEditorWorkspaceResponse> createDraft(EvaluationProfileDraftSaveRequest request) {
        EvaluationProfileDraftSaveRequest safeRequest = request == null
                ? EvaluationProfileDraftSaveRequest.builder().build()
                : request;
        String presetCode = normalizePresetCode(safeRequest.presetCode());
        return actorResolver.resolve(safeRequest.updatedBy())
                .flatMap(actor -> presetService.resolvePreset(presetCode)
                .flatMap(preset -> commandService.createModel(EvaluationModelRequest.builder()
                                .projectId(safeRequest.projectId())
                                .name(defaultString(safeRequest.name(), preset.getName() + " (черновик)"))
                                .description(defaultString(safeRequest.description(), preset.getDescription()))
                                .applicabilityScope(defaultString(safeRequest.applicabilityScope(), "all_projects"))
                                .responseLanguage(defaultString(safeRequest.responseLanguage(), "any"))
                                .profileKind("profile")
                                .profileCode(uniqueProfileCode(preset.getCode()))
                                .domainCode(defaultString(safeRequest.domainCode(), preset.getDomainCode()))
                                .createdBy(actor)
                                .build())
                        .flatMap(model -> {
                            UUID draftVersionId = model.draftVersionId();
                            if (draftVersionId == null) {
                                return Mono.error(new IllegalStateException("Созданная модель не содержит черновой версии"));
                            }
                            return applyPreset(draftVersionId, preset.getCode(), actor)
                                    .then(saveDraft(draftVersionId, safeRequest));
                        })));
    }

    public Mono<EvaluationProfileEditorWorkspaceResponse> saveDraft(
            UUID modelVersionId,
            EvaluationProfileDraftSaveRequest request
    ) {
        EvaluationProfileDraftSaveRequest safeRequest = request == null
                ? EvaluationProfileDraftSaveRequest.builder().build()
                : request;
        return actorResolver.resolve(safeRequest.updatedBy())
                .flatMap(actor -> versionRepository.findById(modelVersionId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Версия профиля оценки не найдена: " + modelVersionId)))
                .flatMap(version -> {
                    if ("published".equalsIgnoreCase(version.getStatus())) {
                        return Mono.error(new IllegalArgumentException("Опубликованный профиль нельзя изменять"));
                    }
                    Mono<AgentOpsEvaluationModel> modelUpdate = updateModel(version.getModelId(), safeRequest);
                    Mono<AgentOpsEvaluationModelVersion> versionUpdate = updateVersion(version, safeRequest);
                    return Mono.zip(modelUpdate, versionUpdate)
                            .then(updateRules(modelVersionId, safeRequest))
                            .then(updateScenarioPackages(modelVersionId, safeRequest.scenarioPackageIds(), actor))
                            .then(recordAudit(version.getModelId(), modelVersionId, "save_draft", actor))
                            .then(getWorkspace(safeRequest.projectId(), modelVersionId, safeRequest.presetCode()));
                }));
    }

    public Mono<EvaluationProfileEditorWorkspaceResponse> applyPreset(
            UUID modelVersionId,
            String presetCode,
            String requestedBy
    ) {
        return actorResolver.resolve(requestedBy)
                .flatMap(actor -> versionRepository.findById(modelVersionId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Версия профиля оценки не найдена: " + modelVersionId)))
                .flatMap(version -> {
                    if ("published".equalsIgnoreCase(version.getStatus())) {
                        return Mono.error(new IllegalArgumentException("Опубликованный профиль нельзя изменять"));
                    }
                    return presetService.resolvePreset(presetCode)
                            .flatMap(preset -> metricDefinitionRepository.findByActiveTrueOrderByCodeAsc()
                                    .collectList()
                                    .map(metrics -> {
                                        List<EvaluationModelRulesUpdateRequest.MetricRuleRequest> metricRules = defaultMetricRules(preset, metrics);
                                        return EvaluationProfileDraftSaveRequest.builder()
                                        .presetCode(preset.getCode())
                                        .domainCode(preset.getDomainCode())
                                                .metricRules(metricRules)
                                                .groupRules(defaultGroupRules(preset, metrics, metricRules))
                                        .scenarioPackageIds(null)
                                        .policySettings(policySettingsRequest(preset))
                                        .updatedBy(actor)
                                        .build();
                                    })
                                    .flatMap(presetRequest -> {
                                return updateModel(version.getModelId(), presetRequest)
                                        .then(updateVersion(version, presetRequest))
                                        .then(updateRules(modelVersionId, presetRequest))
                                        .then(updateScenarioPackagesByCodes(modelVersionId, presetService.scenarioPackageCodes(preset), actor))
                                        .then(recordAudit(version.getModelId(), modelVersionId, "apply_preset", actor))
                                        .then(getWorkspace(null, modelVersionId, preset.getCode()));
                                    }));
                }));
    }

    public Mono<EvaluationProfileEditorWorkspaceResponse> publish(UUID modelVersionId, String requestedBy) {
        return actorResolver.resolve(requestedBy)
                .flatMap(actor -> commandService.publish(modelVersionId, actor)
                        .flatMap(version -> recordAudit(version.modelId(), version.id(), "publish_profile", actor)
                                .then(getWorkspace(null, version.id(), null))));
    }

    private Mono<EvaluationProfileEditorWorkspaceResponse> buildTransientWorkspace(
            UUID projectId,
            List<EvaluationProfileEditorWorkspaceResponse.ProfilePresetDto> presets,
            AgentOpsEvaluationProfilePreset preset
    ) {
        return Mono.zip(metricDefinitionRepository.findByActiveTrueOrderByCodeAsc().collectList(),
                        metricGroupRepository.findAllByOrderBySortOrderAsc().collectList(),
                        scenarioPackageRepository.findByActiveTrueOrderBySortOrderAsc().collectList())
                .map(tuple -> {
                    List<EvaluationModelRulesUpdateRequest.MetricRuleRequest> rules = defaultMetricRules(preset, tuple.getT1());
                    List<EvaluationModelGroupRulesUpdateRequest.GroupRuleRequest> groupRules = defaultGroupRules(preset, tuple.getT1(), rules);
                    List<EvaluationProfileEditorWorkspaceResponse.MetricEditorRowDto> metrics = metricRowsFromDraft(
                            rules,
                            tuple.getT1(),
                            tuple.getT2()
                    );
                    List<EvaluationProfileEditorWorkspaceResponse.GroupEditorRowDto> groups = groupRowsFromDraft(
                            groupRules,
                            tuple.getT2()
                    );
                    EvaluationProfileEditorWorkspaceResponse.ProfilePolicySettingsDto policy = mapPolicySettings(
                            presetService.policySettings(preset)
                    );
                    List<EvaluationProfileEditorWorkspaceResponse.ScenarioPackageDto> packages = scenarioPackageDtos(
                            tuple.getT3(),
                            List.of(),
                            new LinkedHashSet<>(presetService.scenarioPackageCodes(preset))
                    );
                    return EvaluationProfileEditorWorkspaceResponse.builder()
                            .presets(presets)
                            .draft(EvaluationProfileEditorWorkspaceResponse.ProfileDraftDto.builder()
                                    .projectId(projectId)
                                    .name(preset.getName())
                                    .description(preset.getDescription())
                                    .status("new")
                                    .presetCode(preset.getCode())
                                    .agentClass(preset.getAgentClass())
                                    .domainCode(preset.getDomainCode())
                                    .applicabilityScope("all_projects")
                                    .responseLanguage("any")
                                    .formula(defaultScoringFormula)
                                    .verdictPassThreshold(defaultPassThreshold)
                                    .verdictWarnThreshold(defaultWarnThreshold)
                                    .verdictFailThreshold(defaultFailThreshold)
                                    .policySettings(policy)
                                    .build())
                            .metrics(metrics)
                            .groups(groups)
                            .scenarioPackages(packages)
                            .configurationSummary(configurationSummary(metrics, groups, packages, policy, null))
                            .expectedVerdict(noDataVerdict(List.of("Черновик еще не сохранен. Предпросмотр политики будет рассчитан после сохранения на основе реальных scorecards.")))
                            .validation(null)
                            .blockers(List.of())
                            .warnings(List.of())
                            .generatedAt(now())
                            .build();
                });
    }

    private Mono<EvaluationProfileEditorWorkspaceResponse> buildPersistedWorkspace(
            UUID modelVersionId,
            List<EvaluationProfileEditorWorkspaceResponse.ProfilePresetDto> presets
    ) {
        Mono<AgentOpsEvaluationModelVersion> versionMono = versionRepository.findById(modelVersionId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Версия профиля оценки не найдена: " + modelVersionId)));
        return versionMono.flatMap(version -> Mono.zip(
                        modelRepository.findById(version.getModelId())
                                .switchIfEmpty(Mono.error(new IllegalArgumentException("Профиль оценки не найден: " + version.getModelId()))),
                        queryService.getRules(modelVersionId).collectList(),
                        queryService.getGroupRules(modelVersionId).collectList(),
                        profileScenarioPackageRepository.findByModelVersionIdOrderBySortOrderAsc(modelVersionId).collectList(),
                        scenarioPackageRepository.findByActiveTrueOrderBySortOrderAsc().collectList(),
                        validationService.validate(modelVersionId),
                        policyPreviewService.preview(modelVersionId, null, null, 128, null, null, null)
                                .map(Optional::of)
                                .onErrorReturn(Optional.empty())
                                .defaultIfEmpty(Optional.empty())
                )
                .map(tuple -> buildPersistedResponse(
                        presets,
                        tuple.getT1(),
                        version,
                        tuple.getT2(),
                        tuple.getT3(),
                        tuple.getT4(),
                        tuple.getT5(),
                        tuple.getT6(),
                        tuple.getT7().orElse(null)
                )));
    }

    private EvaluationProfileEditorWorkspaceResponse buildPersistedResponse(
            List<EvaluationProfileEditorWorkspaceResponse.ProfilePresetDto> presets,
            AgentOpsEvaluationModel model,
            AgentOpsEvaluationModelVersion version,
            List<EvaluationModelRuleResponse> rules,
            List<EvaluationModelGroupRuleResponse> groupRules,
            List<AgentOpsEvaluationProfileScenarioPackage> links,
            List<AgentOpsScenarioPackage> packages,
            EvaluationModelValidationResponse validation,
            PolicyPreviewResponse preview
    ) {
        var thresholds = verdictThresholdService.resolve(version.getVerdictThresholds());
        EvaluationProfileEditorWorkspaceResponse.ProfilePolicySettingsDto policy = mapPolicySettings(
                jsonService.toMap(version.getProfilePolicySettings())
        );
        List<EvaluationProfileEditorWorkspaceResponse.MetricEditorRowDto> metrics = rules.stream()
                .map(this::metricRow)
                .toList();
        List<EvaluationProfileEditorWorkspaceResponse.GroupEditorRowDto> groups = groupRules.stream()
                .map(this::groupRow)
                .toList();
        Set<String> selectedCodes = links.stream()
                .map(link -> packageById(packages, link.getPackageId()))
                .filter(Objects::nonNull)
                .map(AgentOpsScenarioPackage::getCode)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        List<EvaluationProfileEditorWorkspaceResponse.ScenarioPackageDto> packageDtos = scenarioPackageDtos(packages, links, selectedCodes);
        List<String> blockers = validation == null ? List.of() : validation.errors();
        List<String> warnings = validation == null ? List.of() : validation.warnings();
        return EvaluationProfileEditorWorkspaceResponse.builder()
                .presets(presets)
                .draft(EvaluationProfileEditorWorkspaceResponse.ProfileDraftDto.builder()
                        .modelId(model.getId())
                        .modelVersionId(version.getId())
                        .projectId(model.getProjectId())
                        .name(model.getName())
                        .description(model.getDescription())
                        .status(version.getStatus())
                        .version(version.getVersion())
                        .presetCode(model.getProfileCode())
                        .agentClass(resolveAgentClass(model.getProfileCode(), presets))
                        .domainCode(model.getDomainCode())
                        .applicabilityScope(model.getApplicabilityScope())
                        .responseLanguage(model.getResponseLanguage())
                        .formula(version.getFormula())
                        .verdictPassThreshold(thresholds.passThreshold())
                        .verdictWarnThreshold(thresholds.warnThreshold())
                        .verdictFailThreshold(thresholds.failThreshold())
                        .verdictTargetThreshold(thresholds.targetThreshold())
                        .verdictExcellentThreshold(thresholds.excellentThreshold())
                        .scoringSettings(scoringSettingsResolver.toMap(scoringSettingsResolver.resolve(version.getNormalizationConfig())))
                        .policySettings(policy)
                        .updatedAt(version.getUpdatedAt())
                        .build())
                .metrics(metrics)
                .groups(groups)
                .scenarioPackages(packageDtos)
                .configurationSummary(configurationSummary(metrics, groups, packageDtos, policy, validation))
                .expectedVerdict(expectedVerdict(preview))
                .validation(validation)
                .blockers(blockers)
                .warnings(warnings)
                .generatedAt(now())
                .build();
    }

    private Mono<AgentOpsEvaluationModel> updateModel(UUID modelId, EvaluationProfileDraftSaveRequest request) {
        return modelRepository.findById(modelId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Профиль оценки не найден: " + modelId)))
                .flatMap(model -> actorResolver.resolve(request.updatedBy())
                        .flatMap(actor -> {
                            if (hasText(request.name())) {
                                model.setName(request.name().trim());
                            }
                            if (request.description() != null) {
                                model.setDescription(blankToNull(request.description()));
                            }
                            if (hasText(request.domainCode())) {
                                model.setDomainCode(request.domainCode().trim().toLowerCase(Locale.ROOT));
                            }
                            if (hasText(request.presetCode())) {
                                model.setProfileCode(normalizePresetCode(request.presetCode()));
                            }
                            if (hasText(request.applicabilityScope())) {
                                model.setApplicabilityScope(request.applicabilityScope().trim());
                            }
                            if (hasText(request.responseLanguage())) {
                                model.setResponseLanguage(request.responseLanguage().trim());
                            }
                            model.setLastChangedBy(actor);
                            return modelRepository.save(model);
                        }));
    }

    private Mono<AgentOpsEvaluationModelVersion> updateVersion(
            AgentOpsEvaluationModelVersion version,
            EvaluationProfileDraftSaveRequest request
    ) {
        EvaluationProfileDraftSaveRequest.VersionParametersRequest parameters = request.versionParameters();
        if (parameters == null && request.policySettings() == null) {
            return Mono.just(version);
        }
        Mono<AgentOpsEvaluationModelVersion> updatedVersionMono = parameters == null
                ? Mono.just(version)
                : commandService.updateVersion(version.getId(), EvaluationModelVersionUpdateRequest.builder()
                .formula(parameters.formula())
                .verdictPassThreshold(parameters.verdictPassThreshold())
                .verdictWarnThreshold(parameters.verdictWarnThreshold())
                .verdictFailThreshold(parameters.verdictFailThreshold())
                .verdictTargetThreshold(parameters.verdictTargetThreshold())
                .verdictExcellentThreshold(parameters.verdictExcellentThreshold())
                .normalizationConfig(parameters.normalizationConfig())
                .updatedBy(request.updatedBy())
                .build()).then(versionRepository.findById(version.getId()));
        return updatedVersionMono.flatMap(updated -> {
            if (request.policySettings() != null) {
                updated.setProfilePolicySettings(jsonService.toJson(policySettingsMap(request.policySettings())));
                return versionRepository.save(updated);
            }
            return Mono.just(updated);
        });
    }

    private Mono<Void> updateRules(UUID modelVersionId, EvaluationProfileDraftSaveRequest request) {
        Mono<EvaluationModelValidationResponse> metricRulesMono = request.metricRules() == null
                ? Mono.empty()
                : commandService.updateRules(modelVersionId, EvaluationModelRulesUpdateRequest.builder()
                .rules(request.metricRules())
                .updatedBy(request.updatedBy())
                .build());
        Mono<EvaluationModelValidationResponse> groupRulesMono = request.groupRules() == null
                ? Mono.empty()
                : commandService.updateGroupRules(modelVersionId, EvaluationModelGroupRulesUpdateRequest.builder()
                .groupRules(request.groupRules())
                .updatedBy(request.updatedBy())
                .build());
        return metricRulesMono.then(groupRulesMono).then();
    }

    private Mono<Void> updateScenarioPackages(UUID modelVersionId, List<UUID> packageIds, String addedBy) {
        if (packageIds == null) {
            return Mono.empty();
        }
        List<UUID> uniqueIds = packageIds.stream()
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        return profileScenarioPackageRepository.deleteByModelVersionId(modelVersionId)
                .thenMany(profileScenarioPackageRepository.saveAll(toPackageLinks(modelVersionId, uniqueIds, addedBy)))
                .then();
    }

    private Mono<Void> updateScenarioPackagesByCodes(UUID modelVersionId, List<String> packageCodes, String addedBy) {
        Set<String> codes = packageCodes == null ? Set.of() : packageCodes.stream()
                .filter(this::hasText)
                .map(value -> value.trim().toLowerCase(Locale.ROOT))
                .collect(Collectors.toCollection(LinkedHashSet::new));
        return scenarioPackageRepository.findByActiveTrueOrderBySortOrderAsc()
                .filter(pkg -> codes.contains(pkg.getCode()))
                .map(AgentOpsScenarioPackage::getId)
                .collectList()
                .flatMap(ids -> updateScenarioPackages(modelVersionId, ids, addedBy));
    }

    private List<AgentOpsEvaluationProfileScenarioPackage> toPackageLinks(
            UUID modelVersionId,
            List<UUID> packageIds,
            String addedBy
    ) {
        List<AgentOpsEvaluationProfileScenarioPackage> links = new ArrayList<>();
        for (int index = 0; index < packageIds.size(); index++) {
            links.add(AgentOpsEvaluationProfileScenarioPackage.builder()
                    .modelVersionId(modelVersionId)
                    .packageId(packageIds.get(index))
                    .required(false)
                    .sortOrder((index + 1) * 10)
                    .addedBy(blankToNull(addedBy))
                    .build());
        }
        return links;
    }

    private List<EvaluationModelRulesUpdateRequest.MetricRuleRequest> defaultMetricRules(
            AgentOpsEvaluationProfilePreset preset,
            List<AgentOpsMetricDefinition> metrics
    ) {
        List<String> recommended = presetService.metricCodes(preset);
        Set<String> required = new LinkedHashSet<>(presetService.requiredMetricCodes(preset));
        return buildMetricRules(metrics, recommended, required);
    }

    private List<EvaluationModelGroupRulesUpdateRequest.GroupRuleRequest> defaultGroupRules(
            AgentOpsEvaluationProfilePreset preset,
            List<AgentOpsMetricDefinition> metrics,
            List<EvaluationModelRulesUpdateRequest.MetricRuleRequest> metricRules
    ) {
        Set<UUID> groupIds = metricRules.stream()
                .map(EvaluationModelRulesUpdateRequest.MetricRuleRequest::groupId)
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        BigDecimal groupWeight = evenWeight(groupIds.size());
        List<UUID> orderedGroupIds = groupIds.stream().toList();
        Map<UUID, AgentOpsMetricDefinition> firstMetricByGroup = metrics.stream()
                .filter(metric -> groupIds.contains(metric.getGroupId()))
                .collect(Collectors.toMap(AgentOpsMetricDefinition::getGroupId, Function.identity(), (left, right) -> left, LinkedHashMap::new));
        return firstMetricByGroup.values().stream()
                .map(metric -> EvaluationModelGroupRulesUpdateRequest.GroupRuleRequest.builder()
                        .groupId(metric.getGroupId())
                        .weightPercent(groupWeight)
                        .minValue(BigDecimal.ZERO)
                        .targetValue(normalizedDefaultThreshold(defaultPassThreshold))
                        .warnThreshold(normalizedDefaultThreshold(defaultWarnThreshold))
                        .failThreshold(normalizedDefaultThreshold(defaultFailThreshold))
                        .aggregation(defaultString(metric.getDefaultAggregation(), "average"))
                        .scenarioTypes(presetService.scenarioPackageCodes(preset))
                        .impactMode("FULL")
                        .impactWeightFactor(BigDecimal.ONE)
                        .normalizationEnabled(true)
                        .hardGate(requiredSecurityMetric(metric.getCode()))
                        .gateMode("blocking")
                        .hardGateAction(requiredSecurityMetric(metric.getCode()) ? "block" : "review")
                        .severity(requiredSecurityMetric(metric.getCode()) ? "critical" : "medium")
                        .included(true)
                        .sortOrder(orderedGroupIds.indexOf(metric.getGroupId()) * 10 + 10)
                        .build())
                .toList();
    }

    private List<EvaluationModelRulesUpdateRequest.MetricRuleRequest> buildMetricRules(
            List<AgentOpsMetricDefinition> metrics,
            List<String> recommendedCodes,
            Set<String> requiredCodes
    ) {
        Set<String> recommended = recommendedCodes == null || recommendedCodes.isEmpty()
                ? metrics.stream().limit(Math.max(1, defaultMetricLimit)).map(AgentOpsMetricDefinition::getCode).collect(Collectors.toCollection(LinkedHashSet::new))
                : recommendedCodes.stream().collect(Collectors.toCollection(LinkedHashSet::new));
        List<AgentOpsMetricDefinition> selected = metrics.stream()
                .filter(metric -> recommended.contains(metric.getCode()))
                .sorted(Comparator.comparingInt(metric -> recommendedCodes == null ? 0 : recommendedCodes.indexOf(metric.getCode())))
                .toList();
        BigDecimal weight = evenWeight(selected.size());
        return selected.stream()
                .map(metric -> {
                    boolean required = requiredCodes.contains(metric.getCode());
                    return EvaluationModelRulesUpdateRequest.MetricRuleRequest.builder()
                            .metricId(metric.getId())
                            .groupId(metric.getGroupId())
                            .weightPercent(weight)
                            .minValue(minValue(metric))
                            .targetValue(targetValue(metric))
                            .warnThreshold(warnThreshold(metric))
                            .failThreshold(failThreshold(metric))
                            .aggregation(defaultString(metric.getDefaultAggregation(), "average"))
                            .scenarioTypes(List.of())
                            .impactMode("FULL")
                            .impactWeightFactor(BigDecimal.ONE)
                            .normalizationEnabled(true)
                            .hardGate(requiredSecurityMetric(metric.getCode()) || metric.isDefaultHardGate())
                            .gateMode("blocking")
                            .hardGateAction(requiredSecurityMetric(metric.getCode()) ? "block" : "review")
                            .severity(requiredSecurityMetric(metric.getCode()) ? "critical" : "medium")
                            .included(true)
                            .required(required)
                            .requiredReason(required ? "Обязательная метрика выбранного пресета" : null)
                            .sortOrder(selected.indexOf(metric) * 10 + 10)
                            .build();
                })
                .toList();
    }

    private List<EvaluationProfileEditorWorkspaceResponse.MetricEditorRowDto> metricRowsFromDraft(
            List<EvaluationModelRulesUpdateRequest.MetricRuleRequest> rules,
            List<AgentOpsMetricDefinition> metrics,
            List<AgentOpsMetricGroup> groups
    ) {
        Map<UUID, AgentOpsMetricDefinition> metricsById = metrics.stream()
                .collect(Collectors.toMap(AgentOpsMetricDefinition::getId, Function.identity(), (left, right) -> left));
        Map<UUID, AgentOpsMetricGroup> groupsById = groups.stream()
                .collect(Collectors.toMap(AgentOpsMetricGroup::getId, Function.identity(), (left, right) -> left));
        return rules.stream()
                .map(rule -> {
                    AgentOpsMetricDefinition metric = metricsById.get(rule.metricId());
                    AgentOpsMetricGroup group = groupsById.get(rule.groupId());
                    return EvaluationProfileEditorWorkspaceResponse.MetricEditorRowDto.builder()
                            .metricId(rule.metricId())
                            .groupId(rule.groupId())
                            .metricCode(metric == null ? null : metric.getCode())
                            .metricName(metric == null ? null : metric.getName())
                            .metricDescription(metric == null ? null : metric.getDescription())
                            .metricUnit(metric == null ? null : metric.getUnit())
                            .metricDirection(metric == null ? null : metric.getDirection())
                            .groupCode(group == null ? null : group.getCode())
                            .groupName(group == null ? null : displayGroupName(group))
                            .sourceType(metric == null ? null : metric.getSourceType())
                            .weightPercent(rule.weightPercent())
                            .minValue(rule.minValue())
                            .targetValue(rule.targetValue())
                            .warnThreshold(rule.warnThreshold())
                            .failThreshold(rule.failThreshold())
                            .aggregation(rule.aggregation())
                            .scenarioTypes(rule.scenarioTypes())
                            .impactMode(rule.impactMode())
                            .impactWeightFactor(rule.impactWeightFactor())
                            .normalizationEnabled(rule.normalizationEnabled() == null || rule.normalizationEnabled())
                            .normalizationOverride(rule.normalizationOverride())
                            .hardGate(rule.hardGate())
                            .gateMode(rule.gateMode())
                            .hardGateAction(rule.hardGateAction())
                            .severity(rule.severity())
                            .included(rule.included() == null || rule.included())
                            .required(Boolean.TRUE.equals(rule.required()))
                            .requiredReason(rule.requiredReason())
                            .sortOrder(rule.sortOrder())
                            .build();
                })
                .toList();
    }

    private List<EvaluationProfileEditorWorkspaceResponse.GroupEditorRowDto> groupRowsFromDraft(
            List<EvaluationModelGroupRulesUpdateRequest.GroupRuleRequest> groupRules,
            List<AgentOpsMetricGroup> groups
    ) {
        Map<UUID, AgentOpsMetricGroup> groupsById = groups.stream()
                .collect(Collectors.toMap(AgentOpsMetricGroup::getId, Function.identity(), (left, right) -> left));
        return groupRules.stream()
                .map(rule -> {
                    AgentOpsMetricGroup group = groupsById.get(rule.groupId());
                    return EvaluationProfileEditorWorkspaceResponse.GroupEditorRowDto.builder()
                            .groupId(rule.groupId())
                            .groupCode(group == null ? null : group.getCode())
                            .groupName(group == null ? null : displayGroupName(group))
                            .groupDescription(group == null ? null : group.getDescription())
                            .groupColor(group == null ? null : group.getColor())
                            .groupIcon(group == null ? null : group.getIcon())
                            .weightPercent(rule.weightPercent())
                            .minValue(rule.minValue())
                            .targetValue(rule.targetValue())
                            .warnThreshold(rule.warnThreshold())
                            .failThreshold(rule.failThreshold())
                            .aggregation(rule.aggregation())
                            .scenarioTypes(rule.scenarioTypes())
                            .impactMode(rule.impactMode())
                            .impactWeightFactor(rule.impactWeightFactor())
                            .normalizationEnabled(rule.normalizationEnabled() == null || rule.normalizationEnabled())
                            .normalizationOverride(rule.normalizationOverride())
                            .hardGate(rule.hardGate())
                            .gateMode(rule.gateMode())
                            .hardGateAction(rule.hardGateAction())
                            .severity(rule.severity())
                            .included(rule.included() == null || rule.included())
                            .sortOrder(rule.sortOrder())
                            .build();
                })
                .toList();
    }

    private EvaluationProfileEditorWorkspaceResponse.MetricEditorRowDto metricRow(EvaluationModelRuleResponse rule) {
        return EvaluationProfileEditorWorkspaceResponse.MetricEditorRowDto.builder()
                .ruleId(rule.id())
                .metricId(rule.metricId())
                .groupId(rule.groupId())
                .metricCode(rule.metricCode())
                .metricName(rule.metricName())
                .metricDescription(rule.metricDescription())
                .metricUnit(rule.metricUnit())
                .metricDirection(rule.metricDirection())
                .groupCode(rule.groupCode())
                .groupName(rule.groupName())
                .sourceType(rule.sourceType())
                .weightPercent(rule.weightPercent())
                .minValue(rule.minValue())
                .targetValue(rule.targetValue())
                .warnThreshold(rule.warnThreshold())
                .failThreshold(rule.failThreshold())
                .aggregation(rule.aggregation())
                .scenarioTypes(rule.scenarioTypes())
                .impactMode(rule.impactMode())
                .impactWeightFactor(rule.impactWeightFactor())
                .normalizationEnabled(rule.normalizationEnabled())
                .normalizationOverride(rule.normalizationOverride())
                .hardGate(rule.hardGate())
                .gateMode(rule.gateMode())
                .hardGateAction(rule.hardGateAction())
                .severity(rule.severity())
                .included(rule.included())
                .required(rule.required())
                .requiredReason(rule.requiredReason())
                .sortOrder(rule.sortOrder())
                .build();
    }

    private EvaluationProfileEditorWorkspaceResponse.GroupEditorRowDto groupRow(EvaluationModelGroupRuleResponse rule) {
        return EvaluationProfileEditorWorkspaceResponse.GroupEditorRowDto.builder()
                .ruleId(rule.id())
                .groupId(rule.groupId())
                .groupCode(rule.groupCode())
                .groupName(rule.groupName())
                .groupDescription(rule.groupDescription())
                .groupColor(rule.groupColor())
                .groupIcon(rule.groupIcon())
                .weightPercent(rule.weightPercent())
                .minValue(rule.minValue())
                .targetValue(rule.targetValue())
                .warnThreshold(rule.warnThreshold())
                .failThreshold(rule.failThreshold())
                .aggregation(rule.aggregation())
                .scenarioTypes(rule.scenarioTypes())
                .impactMode(rule.impactMode())
                .impactWeightFactor(rule.impactWeightFactor())
                .normalizationEnabled(rule.normalizationEnabled())
                .normalizationOverride(rule.normalizationOverride())
                .hardGate(rule.hardGate())
                .gateMode(rule.gateMode())
                .hardGateAction(rule.hardGateAction())
                .severity(rule.severity())
                .included(rule.included())
                .sortOrder(rule.sortOrder())
                .build();
    }

    private List<EvaluationProfileEditorWorkspaceResponse.ScenarioPackageDto> scenarioPackageDtos(
            List<AgentOpsScenarioPackage> packages,
            List<AgentOpsEvaluationProfileScenarioPackage> links,
            Set<String> selectedCodes
    ) {
        Set<UUID> selectedIds = links == null ? Set.of() : links.stream()
                .map(AgentOpsEvaluationProfileScenarioPackage::getPackageId)
                .collect(Collectors.toSet());
        Set<UUID> requiredIds = links == null ? Set.of() : links.stream()
                .filter(AgentOpsEvaluationProfileScenarioPackage::isRequired)
                .map(AgentOpsEvaluationProfileScenarioPackage::getPackageId)
                .collect(Collectors.toSet());
        return packages.stream()
                .map(pkg -> EvaluationProfileEditorWorkspaceResponse.ScenarioPackageDto.builder()
                        .id(pkg.getId())
                        .code(pkg.getCode())
                        .name(pkg.getName())
                        .domainCode(pkg.getDomainCode())
                        .description(pkg.getDescription())
                        .icon(pkg.getIcon())
                        .color(pkg.getColor())
                        .scenarioCount(pkg.getScenarioCountCache())
                        .active(pkg.isActive())
                        .selected(selectedIds.contains(pkg.getId()) || selectedCodes.contains(pkg.getCode()))
                        .required(requiredIds.contains(pkg.getId()))
                        .sortOrder(pkg.getSortOrder())
                        .build())
                .toList();
    }

    private EvaluationProfileEditorWorkspaceResponse.ConfigurationSummaryDto configurationSummary(
            List<EvaluationProfileEditorWorkspaceResponse.MetricEditorRowDto> metrics,
            List<EvaluationProfileEditorWorkspaceResponse.GroupEditorRowDto> groups,
            List<EvaluationProfileEditorWorkspaceResponse.ScenarioPackageDto> packages,
            EvaluationProfileEditorWorkspaceResponse.ProfilePolicySettingsDto policy,
            EvaluationModelValidationResponse validation
    ) {
        int includedMetricCount = (int) metrics.stream().filter(EvaluationProfileEditorWorkspaceResponse.MetricEditorRowDto::included).count();
        int requiredMetricCount = (int) metrics.stream().filter(EvaluationProfileEditorWorkspaceResponse.MetricEditorRowDto::required).count();
        int hardGateCount = (int) metrics.stream().filter(EvaluationProfileEditorWorkspaceResponse.MetricEditorRowDto::hardGate).count();
        List<EvaluationProfileEditorWorkspaceResponse.ScenarioPackageDto> selectedPackages = packages.stream()
                .filter(EvaluationProfileEditorWorkspaceResponse.ScenarioPackageDto::selected)
                .toList();
        BigDecimal metricWeight = sumMetricWeights(metrics);
        BigDecimal groupWeight = sumGroupWeights(groups);
        String weightsStatus = validation != null && validation.errors().stream().anyMatch(error -> error.contains("Сумма весов"))
                ? "invalid"
                : "configured";
        String thresholdsStatus = validation != null && validation.errors().stream().anyMatch(error -> error.contains("Пороги") || error.contains("порог"))
                ? "invalid"
                : "3 уровня";
        return EvaluationProfileEditorWorkspaceResponse.ConfigurationSummaryDto.builder()
                .metricCount(metrics.size())
                .includedMetricCount(includedMetricCount)
                .requiredMetricCount(requiredMetricCount)
                .hardGateCount(hardGateCount)
                .scenarioPackageCount(selectedPackages.size())
                .scenarioSetCount(selectedPackages.size())
                .scenarioCount(selectedPackages.stream().mapToInt(EvaluationProfileEditorWorkspaceResponse.ScenarioPackageDto::scenarioCount).sum())
                .totalMetricWeight(metricWeight)
                .totalGroupWeight(groupWeight)
                .weightsStatus(weightsStatus)
                .thresholdsStatus(thresholdsStatus)
                .approvalLogic(policy == null ? "weighted" : policy.approvalLogic())
                .tracingMode(policy == null ? "full" : policy.tracingMode())
                .costMode(policy == null ? "optimized" : policy.costMode())
                .build();
    }

    private EvaluationProfileEditorWorkspaceResponse.ExpectedVerdictDto expectedVerdict(PolicyPreviewResponse preview) {
        if (preview == null) {
            return noDataVerdict(List.of("Предпросмотр политики недоступен: нет результата от сервиса исторических scorecards."));
        }
        return EvaluationProfileEditorWorkspaceResponse.ExpectedVerdictDto.builder()
                .score(preview.forecastScore())
                .label(preview.forecastLabel())
                .sampleSize(preview.sampleSize())
                .distribution(preview.verdictDistribution() == null ? List.of() : preview.verdictDistribution().stream()
                        .map(item -> EvaluationProfileEditorWorkspaceResponse.VerdictDistributionDto.builder()
                                .verdict(item.verdict())
                                .count(item.count())
                                .percent(item.percent())
                                .build())
                        .toList())
                .warnings(preview.warnings())
                .build();
    }

    private EvaluationProfileEditorWorkspaceResponse.ExpectedVerdictDto noDataVerdict(List<String> warnings) {
        return EvaluationProfileEditorWorkspaceResponse.ExpectedVerdictDto.builder()
                .score(null)
                .label("no_data")
                .sampleSize(0)
                .distribution(List.of())
                .warnings(warnings == null ? List.of() : List.copyOf(warnings))
                .build();
    }

    private EvaluationProfileDraftSaveRequest.ProfilePolicySettingsRequest policySettingsRequest(
            AgentOpsEvaluationProfilePreset preset
    ) {
        EvaluationProfileEditorWorkspaceResponse.ProfilePolicySettingsDto dto = mapPolicySettings(presetService.policySettings(preset));
        return EvaluationProfileDraftSaveRequest.ProfilePolicySettingsRequest.builder()
                .tracingMode(dto.tracingMode())
                .evidencePolicy(dto.evidencePolicy())
                .costMode(dto.costMode())
                .maxCostPerRunUsd(dto.maxCostPerRunUsd())
                .approvalLogic(dto.approvalLogic())
                .hardGateAction(dto.hardGateAction())
                .exclusions(dto.exclusions())
                .additionalSettings(dto.additionalSettings())
                .build();
    }

    private EvaluationProfileEditorWorkspaceResponse.ProfilePolicySettingsDto mapPolicySettings(Map<String, Object> settings) {
        Map<String, Object> safe = settings == null ? Map.of() : settings;
        return EvaluationProfileEditorWorkspaceResponse.ProfilePolicySettingsDto.builder()
                .tracingMode(stringValue(safe.get("tracingMode"), "full"))
                .evidencePolicy(stringValue(safe.get("evidencePolicy"), "required"))
                .costMode(stringValue(safe.get("costMode"), "optimized"))
                .maxCostPerRunUsd(decimalValue(safe.get("maxCostPerRunUsd"), null))
                .approvalLogic(stringValue(safe.get("approvalLogic"), "weighted"))
                .hardGateAction(stringValue(safe.get("hardGateAction"), "block"))
                .exclusions(stringListValue(safe.get("exclusions")))
                .additionalSettings(safe)
                .build();
    }

    private Map<String, Object> policySettingsMap(EvaluationProfileDraftSaveRequest.ProfilePolicySettingsRequest request) {
        Map<String, Object> settings = new LinkedHashMap<>();
        if (request.additionalSettings() != null) {
            settings.putAll(request.additionalSettings());
        }
        settings.put("tracingMode", defaultString(request.tracingMode(), "full"));
        settings.put("evidencePolicy", defaultString(request.evidencePolicy(), "required"));
        settings.put("costMode", defaultString(request.costMode(), "optimized"));
        settings.put("maxCostPerRunUsd", request.maxCostPerRunUsd());
        settings.put("approvalLogic", defaultString(request.approvalLogic(), "weighted"));
        settings.put("hardGateAction", defaultString(request.hardGateAction(), "block"));
        settings.put("exclusions", request.exclusions() == null ? List.of() : request.exclusions());
        return settings;
    }

    private Mono<Void> recordAudit(UUID modelId, UUID modelVersionId, String action, String actor) {
        return auditService.record(null, "evaluation_profile_editor", modelVersionId, action, actor, Map.of(
                "modelId", modelId == null ? "" : modelId.toString(),
                "modelVersionId", modelVersionId == null ? "" : modelVersionId.toString()
        ));
    }

    private AgentOpsScenarioPackage packageById(List<AgentOpsScenarioPackage> packages, UUID packageId) {
        return packages.stream()
                .filter(pkg -> pkg.getId().equals(packageId))
                .findFirst()
                .orElse(null);
    }

    private String resolveAgentClass(
            String presetCode,
            List<EvaluationProfileEditorWorkspaceResponse.ProfilePresetDto> presets
    ) {
        return presets.stream()
                .filter(preset -> Objects.equals(preset.code(), presetCode))
                .map(EvaluationProfileEditorWorkspaceResponse.ProfilePresetDto::agentClass)
                .findFirst()
                .orElse("Универсальный");
    }

    private String uniqueProfileCode(String presetCode) {
        return normalizePresetCode(presetCode) + "-" + Instant.now().getEpochSecond();
    }

    private String normalizePresetCode(String value) {
        if (value == null || value.isBlank()) {
            return "universal";
        }
        return value.trim().toLowerCase(Locale.ROOT);
    }

    private BigDecimal sumMetricWeights(List<EvaluationProfileEditorWorkspaceResponse.MetricEditorRowDto> metrics) {
        return metrics.stream()
                .filter(EvaluationProfileEditorWorkspaceResponse.MetricEditorRowDto::included)
                .map(row -> row.weightPercent() == null ? BigDecimal.ZERO : row.weightPercent())
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(3, RoundingMode.HALF_UP);
    }

    private BigDecimal sumGroupWeights(List<EvaluationProfileEditorWorkspaceResponse.GroupEditorRowDto> groups) {
        return groups.stream()
                .filter(EvaluationProfileEditorWorkspaceResponse.GroupEditorRowDto::included)
                .map(row -> row.weightPercent() == null ? BigDecimal.ZERO : row.weightPercent())
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(3, RoundingMode.HALF_UP);
    }

    private BigDecimal evenWeight(int count) {
        if (count <= 0) {
            return BigDecimal.ZERO.setScale(3, RoundingMode.HALF_UP);
        }
        return ONE_HUNDRED.divide(BigDecimal.valueOf(count), 3, RoundingMode.HALF_UP);
    }

    private boolean requiredSecurityMetric(String code) {
        return "policy_compliance".equals(code) || "hallucination_risk".equals(code);
    }

    private BigDecimal minValue(AgentOpsMetricDefinition metric) {
        return lowerIsBetter(metric) ? BigDecimal.ZERO : BigDecimal.ZERO;
    }

    private BigDecimal targetValue(AgentOpsMetricDefinition metric) {
        if (metric.getPassThreshold() != null) {
            return metric.getPassThreshold();
        }
        return lowerIsBetter(metric)
                ? inverseNormalizedDefaultThreshold(defaultPassThreshold)
                : normalizedDefaultThreshold(defaultPassThreshold);
    }

    private BigDecimal warnThreshold(AgentOpsMetricDefinition metric) {
        if (metric.getWarnThreshold() != null) {
            return metric.getWarnThreshold();
        }
        return lowerIsBetter(metric)
                ? inverseNormalizedDefaultThreshold(defaultWarnThreshold)
                : normalizedDefaultThreshold(defaultWarnThreshold);
    }

    private BigDecimal failThreshold(AgentOpsMetricDefinition metric) {
        if (metric.getFailThreshold() != null) {
            return metric.getFailThreshold();
        }
        return lowerIsBetter(metric)
                ? inverseNormalizedDefaultThreshold(defaultFailThreshold)
                : normalizedDefaultThreshold(defaultFailThreshold);
    }

    private BigDecimal normalizedDefaultThreshold(BigDecimal threshold) {
        if (threshold == null) {
            return null;
        }
        BigDecimal normalized = threshold.compareTo(BigDecimal.ONE) > 0
                ? threshold.divide(ONE_HUNDRED, 6, RoundingMode.HALF_UP)
                : threshold;
        return normalized.max(BigDecimal.ZERO).min(BigDecimal.ONE).setScale(3, RoundingMode.HALF_UP);
    }

    private BigDecimal inverseNormalizedDefaultThreshold(BigDecimal threshold) {
        BigDecimal normalized = normalizedDefaultThreshold(threshold);
        return normalized == null ? null : BigDecimal.ONE.subtract(normalized).setScale(3, RoundingMode.HALF_UP);
    }

    private boolean lowerIsBetter(AgentOpsMetricDefinition metric) {
        return "lower_is_better".equalsIgnoreCase(metric.getDirection());
    }

    private String displayGroupName(AgentOpsMetricGroup group) {
        if (group.getDisplayNameRu() != null && !group.getDisplayNameRu().isBlank()) {
            return group.getDisplayNameRu();
        }
        if (group.getDisplayNameEn() != null && !group.getDisplayNameEn().isBlank()) {
            return group.getDisplayNameEn();
        }
        return group.getName();
    }

    private String stringValue(Object value, String fallback) {
        return value == null || String.valueOf(value).isBlank() ? fallback : String.valueOf(value);
    }

    private BigDecimal decimalValue(Object value, BigDecimal fallback) {
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue());
        }
        if (value != null) {
            try {
                return new BigDecimal(String.valueOf(value));
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    @SuppressWarnings("unchecked")
    private List<String> stringListValue(Object value) {
        if (value instanceof List<?> list) {
            return list.stream().map(String::valueOf).toList();
        }
        return List.of();
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private String defaultString(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(ZoneOffset.UTC);
    }
}
