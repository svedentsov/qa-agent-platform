package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.DomainProfileAgentTypesUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.DomainProfileCreateRequest;
import com.svedentsov.qa.agentops.api.dto.request.DomainProfileEnvironmentOverrideRequest;
import com.svedentsov.qa.agentops.api.dto.response.DomainProfilesWorkspaceResponse;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModel;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelGroupRule;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelMetricRule;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationProfileAgentType;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationRuleEnvironmentOverride;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelGroupRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelMetricRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationProfileAgentTypeRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationRuleEnvironmentOverrideRepository;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class DomainProfileCommandService {

    private final AgentOpsEvaluationModelRepository modelRepository;
    private final AgentOpsEvaluationModelVersionRepository versionRepository;
    private final AgentOpsEvaluationModelGroupRuleRepository groupRuleRepository;
    private final AgentOpsEvaluationModelMetricRuleRepository ruleRepository;
    private final AgentOpsEvaluationProfileAgentTypeRepository agentTypeRepository;
    private final AgentOpsEvaluationRuleEnvironmentOverrideRepository overrideRepository;
    private final AgentOpsActorResolver actorResolver;
    private final AgentOpsAuditService auditService;
    private final AgentOpsJsonService jsonService;
    private final DomainProfileQueryService queryService;

    @Value("${agentops.scoring.default-formula}")
    private String defaultScoringFormula;

    @Value("${agentops.scoring.default-pass-threshold}")
    private BigDecimal defaultPassThreshold;

    @Value("${agentops.scoring.default-warn-threshold}")
    private BigDecimal defaultWarnThreshold;

    @Value("${agentops.scoring.default-fail-threshold}")
    private BigDecimal defaultFailThreshold;

    public Mono<DomainProfilesWorkspaceResponse> createProfile(DomainProfileCreateRequest request) {
        if (request == null || request.name() == null || request.name().isBlank()) {
            return Mono.error(new IllegalArgumentException("Название профиля обязательно"));
        }
        String domainCode = normalize(request.domainCode(), "universal");
        String profileCode = normalize(request.profileCode(), slug(request.name()));
        return actorResolver.resolve(request.createdBy())
                .flatMap(actor -> {
                    AgentOpsEvaluationModel model = AgentOpsEvaluationModel.builder()
                            .projectId(request.projectId())
                            .name(request.name().trim())
                            .description(request.description())
                            .status("draft")
                            .applicabilityScope("all_projects")
                            .responseLanguage("any")
                            .profileKind("profile")
                            .profileCode(profileCode)
                            .domainCode(domainCode)
                            .inheritsFromModelId(request.inheritsFromModelId())
                            .baseProfile(Boolean.TRUE.equals(request.baseProfile()))
                            .createdBy(actor)
                            .lastChangedBy(actor)
                            .build();
                    return modelRepository.save(model)
                            .flatMap(saved -> createVersion(saved, request.inheritsFromModelId(), actor))
                            .flatMap(savedModel -> replaceAgentTypes(savedModel, request.supportedAgentTypes(), actor))
                            .flatMap(savedModel -> auditService.record(
                                            savedModel.getProjectId(),
                                            "evaluation_domain_profile",
                                            savedModel.getId(),
                                            "create",
                                            actor,
                                    Map.of("domainCode", savedModel.getDomainCode(), "profileCode", savedModel.getProfileCode())
                            )
                                    .then(queryService.getWorkspace(savedModel.getProjectId(), savedModel.getDomainCode(), savedModel.getId(), null)));
                });
    }

    public Mono<DomainProfilesWorkspaceResponse> updateAgentTypes(
            UUID modelId,
            DomainProfileAgentTypesUpdateRequest request
    ) {
        List<String> agentTypes = request == null || request.agentTypes() == null ? List.of() : request.agentTypes();
        String actor = request == null ? null : request.updatedBy();
        return actorResolver.resolve(actor)
                .flatMap(resolvedActor -> modelRepository.findById(modelId)
                        .switchIfEmpty(Mono.error(new IllegalArgumentException("Профиль не найден: " + modelId)))
                        .flatMap(model -> replaceAgentTypes(model, agentTypes, resolvedActor))
                        .flatMap(model -> {
                            model.setLastChangedBy(resolvedActor);
                            return modelRepository.save(model);
                        })
                        .flatMap(model -> auditService.record(
                                        model.getProjectId(),
                                        "evaluation_domain_profile",
                                        model.getId(),
                                        "update_agent_types",
                                        resolvedActor,
                                        Map.of("agentTypes", agentTypes)
                                )
                                .then(queryService.getWorkspace(model.getProjectId(), model.getDomainCode(), model.getId(), null))));
    }

    public Mono<DomainProfilesWorkspaceResponse> upsertEnvironmentOverride(
            UUID modelVersionId,
            DomainProfileEnvironmentOverrideRequest request
    ) {
        if (request == null || request.ruleId() == null) {
            return Mono.error(new IllegalArgumentException("Идентификатор правила обязателен"));
        }
        String environment = normalizeEnvironment(request.environment());
        String ruleKind = normalize(request.ruleKind(), "metric");
        return actorResolver.resolve(request.updatedBy())
                .flatMap(actor -> versionRepository.findById(modelVersionId)
                        .switchIfEmpty(Mono.error(new IllegalArgumentException("Версия профиля не найдена: " + modelVersionId)))
                        .flatMap(version -> modelRepository.findById(version.getModelId())
                                .switchIfEmpty(Mono.error(new IllegalArgumentException("Профиль не найден: " + version.getModelId())))
                                .flatMap(model -> overrideRepository.findByRuleAndEnvironment(request.ruleId(), ruleKind, environment)
                                        .defaultIfEmpty(AgentOpsEvaluationRuleEnvironmentOverride.builder()
                                                .modelVersionId(modelVersionId)
                                                .ruleId(request.ruleId())
                                                .ruleKind(ruleKind)
                                                .environment(environment)
                                                .build())
                                        .flatMap(override -> {
                                            applyOverride(override, request, actor, modelVersionId, ruleKind, environment);
                                            return overrideRepository.save(override);
                                        })
                                        .flatMap(savedOverride -> refreshOverrideCache(model, actor)
                                                .then(auditService.record(
                                                        model.getProjectId(),
                                                        "evaluation_rule_environment_override",
                                                        savedOverride.getId(),
                                                        "upsert",
                                                        actor,
                                                        Map.of(
                                                                "modelVersionId", modelVersionId.toString(),
                                                                "ruleId", request.ruleId().toString(),
                                                                "environment", environment,
                                                                "ruleKind", ruleKind
                                                        )
                                                ))
                                                .then(queryService.getWorkspace(model.getProjectId(), model.getDomainCode(), model.getId(), environment))))));
    }

    private Mono<AgentOpsEvaluationModel> createVersion(
            AgentOpsEvaluationModel model,
            UUID parentModelId,
            String actor
    ) {
        Mono<UUID> sourceVersionIdMono = parentModelId == null
                ? Mono.empty()
                : modelRepository.findById(parentModelId).flatMap(parent -> Mono.justOrEmpty(selectedVersionId(parent)));

        return sourceVersionIdMono
                .flatMap(sourceVersionId -> createVersionWithSource(model, sourceVersionId, actor))
                .switchIfEmpty(createVersionWithSource(model, null, actor));
    }

    private Mono<AgentOpsEvaluationModel> createVersionWithSource(
            AgentOpsEvaluationModel model,
            UUID sourceVersionId,
            String actor
    ) {
        AgentOpsEvaluationModelVersion version = AgentOpsEvaluationModelVersion.builder()
                .modelId(model.getId())
                .sourceVersionId(sourceVersionId)
                .version(nextDraftVersionName())
                .status("draft")
                .formula(defaultScoringFormula)
                .normalizationConfig(Json.of("{}"))
                .verdictThresholds(jsonService.toJson(Map.of(
                        "pass", defaultPassThreshold,
                        "warn", defaultWarnThreshold,
                        "fail", defaultFailThreshold
                )))
                .createdBy(actor)
                .build();
        return versionRepository.save(version)
                .flatMap(savedVersion -> copyRules(sourceVersionId, savedVersion.getId())
                        .then(Mono.defer(() -> {
                            model.setDraftVersionId(savedVersion.getId());
                            return modelRepository.save(model);
                        })));
    }

    private Mono<AgentOpsEvaluationModel> replaceAgentTypes(
            AgentOpsEvaluationModel model,
            List<String> agentTypes,
            String actor
    ) {
        List<AgentOpsEvaluationProfileAgentType> links = agentTypes == null ? List.of() : agentTypes.stream()
                .filter(agentType -> agentType != null && !agentType.isBlank())
                .distinct()
                .map(agentType -> AgentOpsEvaluationProfileAgentType.builder()
                        .modelId(model.getId())
                        .agentType(agentType.trim())
                        .supported(true)
                        .addedBy(actor)
                        .build())
                .toList();
        return agentTypeRepository.deleteByModelId(model.getId())
                .thenMany(Flux.fromIterable(links))
                .flatMap(agentTypeRepository::save)
                .then(Mono.just(model));
    }

    private Mono<Void> copyRules(UUID sourceVersionId, UUID targetVersionId) {
        if (sourceVersionId == null) {
            return Mono.empty();
        }
        Mono<Void> copyMetricRules = ruleRepository.findByModelVersionIdOrderBySortOrderAsc(sourceVersionId)
                .map(rule -> copyRule(rule, targetVersionId))
                .collectList()
                .flatMapMany(ruleRepository::saveAll)
                .then();
        Mono<Void> copyGroupRules = groupRuleRepository.findByModelVersionIdOrderBySortOrderAsc(sourceVersionId)
                .map(rule -> copyGroupRule(rule, targetVersionId))
                .collectList()
                .flatMapMany(groupRuleRepository::saveAll)
                .then();
        return copyMetricRules.then(copyGroupRules);
    }

    private AgentOpsEvaluationModelMetricRule copyRule(AgentOpsEvaluationModelMetricRule source, UUID targetVersionId) {
        return AgentOpsEvaluationModelMetricRule.builder()
                .modelVersionId(targetVersionId)
                .metricId(source.getMetricId())
                .groupId(source.getGroupId())
                .weightPercent(source.getWeightPercent())
                .minValue(source.getMinValue())
                .targetValue(source.getTargetValue())
                .warnThreshold(source.getWarnThreshold())
                .failThreshold(source.getFailThreshold())
                .aggregation(source.getAggregation())
                .scenarioTypes(source.getScenarioTypes())
                .impactMode(source.getImpactMode())
                .impactWeightFactor(source.getImpactWeightFactor())
                .normalizationEnabled(source.isNormalizationEnabled())
                .normalizationOverride(source.getNormalizationOverride())
                .hardGate(source.isHardGate())
                .gateMode(source.getGateMode())
                .hardGateAction(source.getHardGateAction())
                .severity(source.getSeverity())
                .escalationTarget(source.getEscalationTarget())
                .escalationPolicy(source.getEscalationPolicy())
                .escalationSlaMinutes(source.getEscalationSlaMinutes())
                .included(source.isIncluded())
                .sortOrder(source.getSortOrder())
                .build();
    }

    private AgentOpsEvaluationModelGroupRule copyGroupRule(AgentOpsEvaluationModelGroupRule source, UUID targetVersionId) {
        return AgentOpsEvaluationModelGroupRule.builder()
                .modelVersionId(targetVersionId)
                .groupId(source.getGroupId())
                .weightPercent(source.getWeightPercent())
                .minValue(source.getMinValue())
                .targetValue(source.getTargetValue())
                .warnThreshold(source.getWarnThreshold())
                .failThreshold(source.getFailThreshold())
                .aggregation(source.getAggregation())
                .scenarioTypes(source.getScenarioTypes())
                .impactMode(source.getImpactMode())
                .impactWeightFactor(source.getImpactWeightFactor())
                .normalizationEnabled(source.isNormalizationEnabled())
                .normalizationOverride(source.getNormalizationOverride())
                .hardGate(source.isHardGate())
                .gateMode(source.getGateMode())
                .hardGateAction(source.getHardGateAction())
                .severity(source.getSeverity())
                .escalationTarget(source.getEscalationTarget())
                .escalationPolicy(source.getEscalationPolicy())
                .escalationSlaMinutes(source.getEscalationSlaMinutes())
                .included(source.isIncluded())
                .sortOrder(source.getSortOrder())
                .build();
    }

    private Mono<AgentOpsEvaluationModel> refreshOverrideCache(AgentOpsEvaluationModel model, String actor) {
        UUID versionId = selectedVersionId(model);
        if (versionId == null) {
            model.setLastChangedBy(actor);
            return modelRepository.save(model);
        }
        return overrideRepository.findByModelVersionIdOrderByEnvironmentAscRuleKindAsc(versionId)
                .count()
                .flatMap(count -> {
                    model.setOverrideCountCache(Math.toIntExact(count));
                    model.setLastChangedBy(actor);
                    return modelRepository.save(model);
                });
    }

    private void applyOverride(
            AgentOpsEvaluationRuleEnvironmentOverride override,
            DomainProfileEnvironmentOverrideRequest request,
            String actor,
            UUID modelVersionId,
            String ruleKind,
            String environment
    ) {
        override.setModelVersionId(modelVersionId);
        override.setRuleId(request.ruleId());
        override.setRuleKind(ruleKind);
        override.setEnvironment(environment);
        override.setWeightPercent(request.weightPercent());
        override.setWarnThreshold(request.warnThreshold());
        override.setFailThreshold(request.failThreshold());
        override.setHardGate(request.hardGate());
        override.setGateMode(blankToNull(request.gateMode()));
        override.setHardGateAction(blankToNull(request.hardGateAction()));
        override.setSeverity(blankToNull(request.severity()));
        override.setEscalationTarget(blankToNull(request.escalationTarget()));
        override.setEscalationPolicy(blankToNull(request.escalationPolicy()));
        override.setEscalationSlaMinutes(request.escalationSlaMinutes());
        override.setUpdatedBy(actor);
    }

    private UUID selectedVersionId(AgentOpsEvaluationModel model) {
        if (model.getDraftVersionId() != null) {
            return model.getDraftVersionId();
        }
        return model.getPublishedVersionId();
    }

    private String nextDraftVersionName() {
        return "draft-" + OffsetDateTime.now(ZoneOffset.UTC).toEpochSecond();
    }

    private String normalizeEnvironment(String environment) {
        if (environment == null || environment.isBlank()) {
            throw new IllegalArgumentException("Среда обязательна для переопределения правила");
        }
        return environment.trim();
    }

    private String normalize(String value, String fallback) {
        return value == null || value.isBlank()
                ? fallback
                : value.trim().toLowerCase(java.util.Locale.ROOT).replace(' ', '-');
    }

    private String slug(String value) {
        String slug = value == null ? "" : value.trim()
                .toLowerCase(java.util.Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("(^-|-$)", "");
        return slug.isBlank() ? "custom-profile" : slug;
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
