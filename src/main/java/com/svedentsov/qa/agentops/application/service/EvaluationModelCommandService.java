package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.EvaluationModelRequest;
import com.svedentsov.qa.agentops.api.dto.request.EvaluationModelGroupRulesBulkUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.EvaluationModelGroupRulesUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.EvaluationModelRulesBulkUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.EvaluationModelRulesUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.EvaluationModelStarredRequest;
import com.svedentsov.qa.agentops.api.dto.request.EvaluationModelVersionRequest;
import com.svedentsov.qa.agentops.api.dto.request.EvaluationModelVersionUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelSummaryResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelValidationResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelVersionResponse;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModel;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelGroupRule;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelMetricRule;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelGroupRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelMetricRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoreVerdictThresholds;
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
public class EvaluationModelCommandService {

    private final AgentOpsEvaluationModelRepository modelRepository;
    private final AgentOpsEvaluationModelVersionRepository versionRepository;
    private final AgentOpsEvaluationModelGroupRuleRepository groupRuleRepository;
    private final AgentOpsEvaluationModelMetricRuleRepository ruleRepository;
    private final EvaluationModelValidationService validationService;
    private final AgentOpsAuditService auditService;
    private final AgentOpsActorResolver actorResolver;
    private final ModelValidationRunService validationRunService;
    private final MetricsHubSnapshotService metricsHubSnapshotService;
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

    public Mono<EvaluationModelSummaryResponse> createModel(EvaluationModelRequest request) {
        if (request.name() == null || request.name().isBlank()) {
            return Mono.error(new IllegalArgumentException("Название модели обязательно"));
        }

        return actorResolver.resolve(request.createdBy())
                .flatMap(actor -> {
                    AgentOpsEvaluationModel model = AgentOpsEvaluationModel.builder()
                            .projectId(request.projectId())
                            .name(request.name().trim())
                            .description(request.description())
                            .status("draft")
                            .applicabilityScope(policyScope(request.applicabilityScope()))
                            .responseLanguage(responseLanguage(request.responseLanguage()))
                            .profileKind(profileKind(request.profileKind()))
                            .profileCode(profileCode(request.profileCode(), request.name()))
                            .domainCode(domainCode(request.domainCode()))
                            .inheritsFromModelId(request.inheritsFromModelId())
                            .baseProfile(Boolean.TRUE.equals(request.baseProfile()))
                            .starred(Boolean.TRUE.equals(request.starred()))
                            .createdBy(actor)
                            .lastChangedBy(actor)
                            .build();

                    return modelRepository.save(model)
                            .flatMap(saved -> {
                                AgentOpsEvaluationModelVersion version = draftVersion(saved.getId(), "0.1.0", actor);
                                return versionRepository.save(version)
                                        .flatMap(savedVersion -> {
                                            saved.setDraftVersionId(savedVersion.getId());
                                            return modelRepository.save(saved);
                                        });
                            })
                            .map(this::mapModel)
                            .flatMap(response -> auditService.record(
                                            response.projectId(),
                                            "evaluation_model",
                                            response.id(),
                                            "create",
                                            actor,
                                            java.util.Map.of("name", response.name())
                                    )
                                    .thenReturn(response));
                });
    }

    public Mono<EvaluationModelSummaryResponse> updateModelStarred(UUID modelId, EvaluationModelStarredRequest request) {
        boolean starred = request != null && Boolean.TRUE.equals(request.starred());
        String updatedBy = request == null ? null : request.updatedBy();
        return actorResolver.resolve(updatedBy)
                .flatMap(actor -> modelRepository.findById(modelId)
                        .switchIfEmpty(Mono.error(new IllegalArgumentException("Модель оценки не найдена: " + modelId)))
                        .flatMap(model -> {
                            model.setStarred(starred);
                            return modelRepository.save(model)
                                    .flatMap(saved -> auditService.record(
                                                    saved.getProjectId(),
                                                    "evaluation_model",
                                                    saved.getId(),
                                                    starred ? "mark_starred" : "unmark_starred",
                                                    actor,
                                                    java.util.Map.of("starred", starred)
                                            )
                                            .thenReturn(saved));
                        })
                        .map(this::mapModel));
    }

    public Mono<EvaluationModelVersionResponse> createVersion(UUID modelId, EvaluationModelVersionRequest request) {
        return actorResolver.resolve(request.createdBy())
                .flatMap(actor -> modelRepository.findById(modelId)
                        .switchIfEmpty(Mono.error(new IllegalArgumentException("Модель оценки не найдена: " + modelId)))
                        .flatMap(model -> {
                            String versionName = request.version() == null || request.version().isBlank()
                                    ? nextDraftVersionName()
                                    : request.version().trim();
                            AgentOpsEvaluationModelVersion version = draftVersion(modelId, versionName, actor);
                            version.setSourceVersionId(request.sourceVersionId());
                            return versionRepository.save(version)
                                    .flatMap(savedVersion -> copyRulesIfRequested(request.sourceVersionId(), savedVersion.getId())
                                            .then(Mono.defer(() -> {
                                                model.setDraftVersionId(savedVersion.getId());
                                                model.setStatus("draft");
                                                return modelRepository.save(model).thenReturn(savedVersion);
                                            })));
                        })
                        .map(this::mapVersion)
                        .flatMap(response -> auditService.record(
                                        null,
                                        "evaluation_model_version",
                                        response.id(),
                                        "create_version",
                                        actor,
                                        java.util.Map.of("modelId", modelId.toString(), "version", response.version())
                                )
                                .thenReturn(response)));
    }

    public Mono<EvaluationModelVersionResponse> updateVersion(UUID modelVersionId, EvaluationModelVersionUpdateRequest request) {
        EvaluationModelVersionUpdateRequest updateRequest = request == null
                ? EvaluationModelVersionUpdateRequest.builder().build()
                : request;
        return versionRepository.findById(modelVersionId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Версия модели оценки не найдена: " + modelVersionId)))
                .flatMap(version -> {
                    if ("published".equalsIgnoreCase(version.getStatus())) {
                        return Mono.error(new IllegalArgumentException("Опубликованные версии модели нельзя изменять"));
                    }

                    ScoreVerdictThresholds currentThresholds = verdictThresholdService.resolve(version.getVerdictThresholds());
                    String formula = resolveFormula(updateRequest.formula(), version.getFormula());
                    ScoreVerdictThresholds thresholds = resolveThresholds(updateRequest, currentThresholds);
                    validateThresholds(thresholds);

                    version.setFormula(formula);
                    version.setVerdictThresholds(jsonService.toJson(thresholdPayload(thresholds)));
                    if (updateRequest.normalizationConfig() != null) {
                        version.setNormalizationConfig(jsonService.toJson(updateRequest.normalizationConfig()));
                    }

                    return actorResolver.resolve(updateRequest.updatedBy())
                            .flatMap(actor -> versionRepository.save(version)
                                    .flatMap(savedVersion -> auditService.record(
                                                    null,
                                                    "evaluation_model_version",
                                                    savedVersion.getId(),
                                                    "update_parameters",
                                                    actor,
                                                    Map.of(
                                                    "formula", savedVersion.getFormula(),
                                                    "pass", thresholds.passThreshold(),
                                                    "warn", thresholds.warnThreshold(),
                                                    "fail", thresholds.failThreshold(),
                                                    "target", thresholds.targetThreshold(),
                                                    "excellent", thresholds.excellentThreshold()
                                            )
                                    )
                                            .then(metricsHubSnapshotService.invalidateAll())
                                            .thenReturn(savedVersion)));
                })
                .map(this::mapVersion);
    }

    public Mono<EvaluationModelValidationResponse> updateRules(UUID modelVersionId, EvaluationModelRulesUpdateRequest request) {
        if (request.rules() == null) {
            return Mono.error(new IllegalArgumentException("Список правил не должен быть пустым"));
        }

        return actorResolver.resolve(request.updatedBy())
                .flatMap(actor -> versionRepository.findById(modelVersionId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Версия модели оценки не найдена: " + modelVersionId)))
                .flatMap(version -> {
                    if ("published".equalsIgnoreCase(version.getStatus())) {
                        return Mono.error(new IllegalArgumentException("Опубликованные версии модели нельзя изменять"));
                    }
                    List<AgentOpsEvaluationModelMetricRule> rules = request.rules().stream()
                            .map(rule -> mapRule(modelVersionId, rule))
                            .toList();
                    return ruleRepository.deleteByModelVersionId(modelVersionId)
                            .thenMany(ruleRepository.saveAll(rules))
                            .then(validateAs(modelVersionId, actor))
                            .flatMap(validation -> auditService.record(
                                            null,
                                            "evaluation_model_version",
                                            modelVersionId,
                                            "update_rules",
                                            actor,
                                            java.util.Map.of("rulesCount", rules.size())
                                    )
                                    .thenReturn(validation));
                }));
    }

    public Mono<EvaluationModelValidationResponse> updateGroupRules(
            UUID modelVersionId,
            EvaluationModelGroupRulesUpdateRequest request
    ) {
        if (request.groupRules() == null) {
            return Mono.error(new IllegalArgumentException("Список правил групп не должен быть пустым"));
        }

        return actorResolver.resolve(request.updatedBy())
                .flatMap(actor -> versionRepository.findById(modelVersionId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Версия модели оценки не найдена: " + modelVersionId)))
                .flatMap(version -> {
                    if ("published".equalsIgnoreCase(version.getStatus())) {
                        return Mono.error(new IllegalArgumentException("Опубликованные версии модели нельзя изменять"));
                    }
                    List<AgentOpsEvaluationModelGroupRule> groupRules = request.groupRules().stream()
                            .map(rule -> mapGroupRule(modelVersionId, rule))
                            .toList();
                    return groupRuleRepository.deleteByModelVersionId(modelVersionId)
                            .thenMany(groupRuleRepository.saveAll(groupRules))
                            .then(validateAs(modelVersionId, actor))
                            .flatMap(validation -> auditService.record(
                                            null,
                                            "evaluation_model_version",
                                            modelVersionId,
                                            "update_group_rules",
                                            actor,
                                            Map.of("groupRulesCount", groupRules.size())
                                    )
                                    .thenReturn(validation));
                }));
    }

    public Mono<EvaluationModelValidationResponse> bulkUpdateRules(
            UUID modelVersionId,
            EvaluationModelRulesBulkUpdateRequest request
    ) {
        if (request == null) {
            return Mono.error(new IllegalArgumentException("Запрос массового обновления обязателен"));
        }
        return actorResolver.resolve(request.updatedBy())
                .flatMap(actor -> versionRepository.findById(modelVersionId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Версия модели оценки не найдена: " + modelVersionId)))
                .flatMap(version -> {
                    if ("published".equalsIgnoreCase(version.getStatus())) {
                        return Mono.error(new IllegalArgumentException("Опубликованные версии модели нельзя изменять"));
                    }
                    return ruleRepository.findByModelVersionIdOrderBySortOrderAsc(modelVersionId)
                            .collectList()
                            .flatMap(rules -> {
                                List<AgentOpsEvaluationModelMetricRule> selected = selectRules(rules, request.metricIds());
                                if (selected.isEmpty()) {
                                    return Mono.error(new IllegalArgumentException("Для массового обновления не найдено подходящих правил метрик"));
                                }
                                selected.forEach(rule -> applyBulkPatch(rule, request));
                                return ruleRepository.saveAll(rules)
                                        .then(validateAs(modelVersionId, actor))
                                        .flatMap(validation -> auditService.record(
                                                        null,
                                                        "evaluation_model_version",
                                                        modelVersionId,
                                                        "bulk_update_rules",
                                                        actor,
                                                        Map.of("updatedRules", selected.size())
                                                )
                                                .thenReturn(validation));
                            });
                }));
    }

    public Mono<EvaluationModelValidationResponse> bulkUpdateGroupRules(
            UUID modelVersionId,
            EvaluationModelGroupRulesBulkUpdateRequest request
    ) {
        if (request == null) {
            return Mono.error(new IllegalArgumentException("Запрос массового обновления групп обязателен"));
        }
        return actorResolver.resolve(request.updatedBy())
                .flatMap(actor -> versionRepository.findById(modelVersionId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Версия модели оценки не найдена: " + modelVersionId)))
                .flatMap(version -> {
                    if ("published".equalsIgnoreCase(version.getStatus())) {
                        return Mono.error(new IllegalArgumentException("Опубликованные версии модели нельзя изменять"));
                    }
                    return groupRuleRepository.findByModelVersionIdOrderBySortOrderAsc(modelVersionId)
                            .collectList()
                            .flatMap(groupRules -> {
                                List<AgentOpsEvaluationModelGroupRule> selected = selectGroupRules(groupRules, request.groupIds());
                                if (selected.isEmpty()) {
                                    return Mono.error(new IllegalArgumentException("Для массового обновления не найдено подходящих групп метрик"));
                                }
                                selected.forEach(rule -> applyGroupBulkPatch(rule, request));
                                return groupRuleRepository.saveAll(groupRules)
                                        .then(validateAs(modelVersionId, actor))
                                        .flatMap(validation -> auditService.record(
                                                        null,
                                                        "evaluation_model_version",
                                                        modelVersionId,
                                                        "bulk_update_group_rules",
                                                        actor,
                                                        Map.of("updatedGroups", selected.size())
                                                )
                                                .thenReturn(validation));
                            });
                }));
    }

    public Mono<EvaluationModelValidationResponse> validate(UUID modelVersionId) {
        return validate(modelVersionId, null);
    }

    public Mono<EvaluationModelValidationResponse> validate(UUID modelVersionId, String requestedBy) {
        return actorResolver.resolve(requestedBy)
                .flatMap(actor -> validateAs(modelVersionId, actor));
    }

    private Mono<EvaluationModelValidationResponse> validateAs(UUID modelVersionId, String actor) {
        return validationService.validate(modelVersionId)
                .flatMap(validation -> validationRunService.recordValidation(validation, actor)
                        .thenReturn(validation));
    }

    public Mono<EvaluationModelVersionResponse> publish(UUID modelVersionId) {
        return publish(modelVersionId, null);
    }

    public Mono<EvaluationModelVersionResponse> publish(UUID modelVersionId, String requestedBy) {
        return actorResolver.resolve(requestedBy)
                .flatMap(actor -> validateAs(modelVersionId, actor)
                .flatMap(validation -> {
                    if (!validation.valid()) {
                        return Mono.error(new IllegalArgumentException("Версия модели не прошла валидацию: " + validation.errors()));
                    }
                    return versionRepository.findById(modelVersionId);
                })
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Версия модели оценки не найдена: " + modelVersionId)))
                .flatMap(version -> {
                    version.setStatus("published");
                    version.setPublishedAt(OffsetDateTime.now(ZoneOffset.UTC));
                    return versionRepository.save(version)
                            .flatMap(savedVersion -> modelRepository.findById(savedVersion.getModelId())
                                    .flatMap(model -> {
                                        model.setStatus("active");
                                        model.setPublishedVersionId(savedVersion.getId());
                                        if (savedVersion.getId().equals(model.getDraftVersionId())) {
                                            model.setDraftVersionId(null);
                                        }
                                        return modelRepository.save(model).thenReturn(savedVersion);
                                    }));
                })
                .flatMap(version -> auditService.record(
                                    null,
                                    "evaluation_model_version",
                                    version.getId(),
                                    "publish",
                                    actor,
                                    java.util.Map.of("modelId", version.getModelId().toString(), "version", version.getVersion())
                            )
                            .then(metricsHubSnapshotService.invalidateAll())
                            .thenReturn(version))
                )
                .map(this::mapVersion);
    }

    public Mono<EvaluationModelVersionResponse> revertToSource(UUID draftVersionId, String requestedBy) {
        return actorResolver.resolve(requestedBy)
                .flatMap(actor -> versionRepository.findById(draftVersionId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Версия модели оценки не найдена: " + draftVersionId)))
                .flatMap(draft -> {
                    if ("published".equalsIgnoreCase(draft.getStatus())) {
                        return Mono.error(new IllegalArgumentException("Опубликованные версии модели нельзя откатывать"));
                    }
                    if (draft.getSourceVersionId() == null) {
                        return Mono.error(new IllegalArgumentException("Для черновика не задана исходная версия"));
                    }
                    return versionRepository.findById(draft.getSourceVersionId())
                            .switchIfEmpty(Mono.error(new IllegalArgumentException("Исходная версия модели оценки не найдена: " + draft.getSourceVersionId())))
                            .flatMap(source -> {
                                draft.setFormula(source.getFormula());
                                draft.setNormalizationConfig(source.getNormalizationConfig());
                                draft.setVerdictThresholds(source.getVerdictThresholds());
                                return ruleRepository.deleteByModelVersionId(draft.getId())
                                        .then(groupRuleRepository.deleteByModelVersionId(draft.getId()))
                                        .then(copyRulesIfRequested(source.getId(), draft.getId()))
                                        .then(versionRepository.save(draft))
                                        .flatMap(saved -> auditService.record(
                                                        null,
                                                        "evaluation_model_version",
                                                        saved.getId(),
                                                        "revert_to_source",
                                                        actor,
                                                        Map.of("sourceVersionId", source.getId().toString())
                                                )
                                                .then(metricsHubSnapshotService.invalidateAll())
                                                .thenReturn(saved));
                            });
                }))
                .map(this::mapVersion);
    }

    private Mono<Void> copyRulesIfRequested(UUID sourceVersionId, UUID targetVersionId) {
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

    private AgentOpsEvaluationModelVersion draftVersion(UUID modelId, String version, String createdBy) {
        return AgentOpsEvaluationModelVersion.builder()
                .modelId(modelId)
                .version(version)
                .status("draft")
                .formula(defaultScoringFormula)
                .normalizationConfig(Json.of("{}"))
                .verdictThresholds(jsonService.toJson(Map.of(
                        "pass", defaultPassThreshold,
                        "warn", defaultWarnThreshold,
                        "fail", defaultFailThreshold
                )))
                .createdBy(createdBy)
                .build();
    }

    private String resolveFormula(String requestedFormula, String currentFormula) {
        String resolved = requestedFormula == null ? currentFormula : requestedFormula.trim();
        if (resolved == null || resolved.isBlank()) {
            resolved = defaultScoringFormula;
        }
        return resolved.trim();
    }

    private ScoreVerdictThresholds resolveThresholds(
            EvaluationModelVersionUpdateRequest request,
            ScoreVerdictThresholds currentThresholds
    ) {
        BigDecimal pass = request.verdictPassThreshold() == null ? currentThresholds.passThreshold() : request.verdictPassThreshold();
        BigDecimal warn = request.verdictWarnThreshold() == null ? currentThresholds.warnThreshold() : request.verdictWarnThreshold();
        BigDecimal fail = request.verdictFailThreshold() == null ? currentThresholds.failThreshold() : request.verdictFailThreshold();
        BigDecimal target = request.verdictTargetThreshold() == null
                ? max(currentThresholds.targetThreshold(), pass)
                : request.verdictTargetThreshold();
        BigDecimal excellent = request.verdictExcellentThreshold() == null
                ? max(currentThresholds.excellentThreshold(), target)
                : request.verdictExcellentThreshold();
        return new ScoreVerdictThresholds(
                pass,
                warn,
                fail,
                target,
                excellent
        );
    }

    private void validateThresholds(ScoreVerdictThresholds thresholds) {
        BigDecimal pass = thresholds.passThreshold();
        BigDecimal warn = thresholds.warnThreshold();
        BigDecimal fail = thresholds.failThreshold();
        if (pass == null || warn == null || fail == null) {
            throw new IllegalArgumentException("Пороги вердикта обязательны");
        }
        if (fail.compareTo(BigDecimal.ZERO) < 0 || pass.compareTo(BigDecimal.valueOf(100)) > 0) {
            throw new IllegalArgumentException("Пороги вердикта должны быть в шкале 0..100");
        }
        if (pass.compareTo(warn) <= 0 || warn.compareTo(fail) <= 0) {
            throw new IllegalArgumentException("Пороги вердикта должны соблюдать порядок: прохождение > предупреждение > критический");
        }
        BigDecimal target = thresholds.targetThreshold();
        BigDecimal excellent = thresholds.excellentThreshold();
        if (target != null && (target.compareTo(BigDecimal.ZERO) < 0 || target.compareTo(BigDecimal.valueOf(100)) > 0)) {
            throw new IllegalArgumentException("Целевой порог должен быть в шкале 0..100");
        }
        if (excellent != null && (excellent.compareTo(BigDecimal.ZERO) < 0 || excellent.compareTo(BigDecimal.valueOf(100)) > 0)) {
            throw new IllegalArgumentException("Отличный порог должен быть в шкале 0..100");
        }
        if (target != null && target.compareTo(pass) < 0) {
            throw new IllegalArgumentException("Целевой порог должен быть не ниже проходного");
        }
        if (target != null && excellent != null && excellent.compareTo(target) < 0) {
            throw new IllegalArgumentException("Отличный порог должен быть не ниже целевого");
        }
    }

    private BigDecimal max(BigDecimal left, BigDecimal right) {
        if (left == null) {
            return right;
        }
        if (right == null) {
            return left;
        }
        return left.compareTo(right) >= 0 ? left : right;
    }

    private Map<String, Object> thresholdPayload(ScoreVerdictThresholds thresholds) {
        Map<String, Object> payload = new java.util.LinkedHashMap<>();
        payload.put("pass", thresholds.passThreshold());
        payload.put("warn", thresholds.warnThreshold());
        payload.put("fail", thresholds.failThreshold());
        payload.put("target", thresholds.targetThreshold());
        payload.put("excellent", thresholds.excellentThreshold());
        return payload;
    }

    private AgentOpsEvaluationModelMetricRule mapRule(
            UUID modelVersionId,
            EvaluationModelRulesUpdateRequest.MetricRuleRequest request
    ) {
        return AgentOpsEvaluationModelMetricRule.builder()
                .modelVersionId(modelVersionId)
                .metricId(request.metricId())
                .groupId(request.groupId())
                .weightPercent(request.weightPercent())
                .minValue(request.minValue())
                .targetValue(request.targetValue())
                .warnThreshold(request.warnThreshold())
                .failThreshold(request.failThreshold())
                .aggregation(request.aggregation() == null ? "average" : request.aggregation())
                .scenarioTypes(jsonService.toJson(request.scenarioTypes() == null ? List.of() : request.scenarioTypes()))
                .impactMode(defaultString(request.impactMode(), "FULL").toUpperCase(java.util.Locale.ROOT))
                .impactWeightFactor(request.impactWeightFactor() == null ? BigDecimal.ONE : request.impactWeightFactor())
                .normalizationEnabled(request.normalizationEnabled() == null || request.normalizationEnabled())
                .normalizationOverride(blankToNull(request.normalizationOverride()))
                .hardGate(request.hardGate())
                .gateMode(gateMode(request.gateMode(), request.hardGateAction()))
                .hardGateAction(hardGateAction(request.hardGateAction(), request.gateMode()))
                .severity(severity(request.severity(), request.hardGate()))
                .escalationTarget(blankToNull(request.escalationTarget()))
                .escalationPolicy(blankToNull(request.escalationPolicy()))
                .escalationSlaMinutes(request.escalationSlaMinutes())
                .included(request.included() == null || request.included())
                .required(Boolean.TRUE.equals(request.required()))
                .requiredReason(blankToNull(request.requiredReason()))
                .sortOrder(request.sortOrder())
                .build();
    }

    private AgentOpsEvaluationModelGroupRule mapGroupRule(
            UUID modelVersionId,
            EvaluationModelGroupRulesUpdateRequest.GroupRuleRequest request
    ) {
        return AgentOpsEvaluationModelGroupRule.builder()
                .modelVersionId(modelVersionId)
                .groupId(request.groupId())
                .weightPercent(request.weightPercent())
                .minValue(request.minValue() == null ? BigDecimal.ZERO : request.minValue())
                .targetValue(request.targetValue() == null ? BigDecimal.ONE : request.targetValue())
                .warnThreshold(request.warnThreshold() == null ? BigDecimal.valueOf(0.8) : request.warnThreshold())
                .failThreshold(request.failThreshold() == null ? BigDecimal.valueOf(0.6) : request.failThreshold())
                .aggregation(request.aggregation() == null ? "average" : request.aggregation())
                .scenarioTypes(jsonService.toJson(request.scenarioTypes() == null ? List.of() : request.scenarioTypes()))
                .impactMode(defaultString(request.impactMode(), "FULL").toUpperCase(java.util.Locale.ROOT))
                .impactWeightFactor(request.impactWeightFactor() == null ? BigDecimal.ONE : request.impactWeightFactor())
                .normalizationEnabled(request.normalizationEnabled() == null || request.normalizationEnabled())
                .normalizationOverride(blankToNull(request.normalizationOverride()))
                .hardGate(request.hardGate())
                .gateMode(gateMode(request.gateMode(), request.hardGateAction()))
                .hardGateAction(hardGateAction(request.hardGateAction(), request.gateMode()))
                .severity(severity(request.severity(), request.hardGate()))
                .escalationTarget(blankToNull(request.escalationTarget()))
                .escalationPolicy(blankToNull(request.escalationPolicy()))
                .escalationSlaMinutes(request.escalationSlaMinutes())
                .included(request.included() == null || request.included())
                .sortOrder(request.sortOrder())
                .build();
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
                .gateMode(gateMode(source.getGateMode()))
                .hardGateAction(hardGateAction(source.getHardGateAction(), source.getGateMode()))
                .severity(severity(source.getSeverity(), source.isHardGate()))
                .escalationTarget(source.getEscalationTarget())
                .escalationPolicy(source.getEscalationPolicy())
                .escalationSlaMinutes(source.getEscalationSlaMinutes())
                .included(source.isIncluded())
                .required(source.isRequired())
                .requiredReason(source.getRequiredReason())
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
                .gateMode(gateMode(source.getGateMode()))
                .hardGateAction(hardGateAction(source.getHardGateAction(), source.getGateMode()))
                .severity(severity(source.getSeverity(), source.isHardGate()))
                .escalationTarget(source.getEscalationTarget())
                .escalationPolicy(source.getEscalationPolicy())
                .escalationSlaMinutes(source.getEscalationSlaMinutes())
                .included(source.isIncluded())
                .sortOrder(source.getSortOrder())
                .build();
    }

    private EvaluationModelSummaryResponse mapModel(AgentOpsEvaluationModel model) {
        return EvaluationModelSummaryResponse.builder()
                .id(model.getId())
                .projectId(model.getProjectId())
                .name(model.getName())
                .description(model.getDescription())
                .status(model.getStatus())
                .applicabilityScope(model.getApplicabilityScope())
                .responseLanguage(model.getResponseLanguage())
                .profileKind(model.getProfileKind())
                .profileCode(model.getProfileCode())
                .domainCode(model.getDomainCode())
                .inheritsFromModelId(model.getInheritsFromModelId())
                .baseProfile(model.isBaseProfile())
                .starred(model.isStarred())
                .overrideCount(model.getOverrideCountCache())
                .conflictCount(model.getConflictCountCache())
                .draftVersionId(model.getDraftVersionId())
                .publishedVersionId(model.getPublishedVersionId())
                .createdBy(model.getCreatedBy())
                .lastChangedBy(model.getLastChangedBy())
                .createdAt(model.getCreatedAt())
                .updatedAt(model.getUpdatedAt())
                .archivedAt(model.getArchivedAt())
                .build();
    }

    private EvaluationModelVersionResponse mapVersion(AgentOpsEvaluationModelVersion version) {
        ScoreVerdictThresholds thresholds = verdictThresholdService.resolve(version.getVerdictThresholds());
        return EvaluationModelVersionResponse.builder()
                .id(version.getId())
                .modelId(version.getModelId())
                .sourceVersionId(version.getSourceVersionId())
                .version(version.getVersion())
                .status(version.getStatus())
                .formula(version.getFormula())
                .verdictPassThreshold(thresholds.passThreshold())
                .verdictWarnThreshold(thresholds.warnThreshold())
                .verdictFailThreshold(thresholds.failThreshold())
                .verdictTargetThreshold(thresholds.targetThreshold())
                .verdictExcellentThreshold(thresholds.excellentThreshold())
                .scoringSettings(scoringSettingsResolver.toMap(scoringSettingsResolver.resolve(version.getNormalizationConfig())))
                .publishedAt(version.getPublishedAt())
                .createdAt(version.getCreatedAt())
                .updatedAt(version.getUpdatedAt())
                .build();
    }

    private List<AgentOpsEvaluationModelMetricRule> selectRules(
            List<AgentOpsEvaluationModelMetricRule> rules,
            List<UUID> metricIds
    ) {
        if (metricIds == null || metricIds.isEmpty()) {
            return rules;
        }
        return rules.stream()
                .filter(rule -> metricIds.contains(rule.getMetricId()))
                .toList();
    }

    private List<AgentOpsEvaluationModelGroupRule> selectGroupRules(
            List<AgentOpsEvaluationModelGroupRule> groupRules,
            List<UUID> groupIds
    ) {
        if (groupIds == null || groupIds.isEmpty()) {
            return groupRules;
        }
        return groupRules.stream()
                .filter(rule -> groupIds.contains(rule.getGroupId()))
                .toList();
    }

    private void applyBulkPatch(
            AgentOpsEvaluationModelMetricRule rule,
            EvaluationModelRulesBulkUpdateRequest request
    ) {
        if (request.included() != null) {
            rule.setIncluded(request.included());
        }
        if (request.hardGate() != null) {
            rule.setHardGate(request.hardGate());
        }
        if (request.aggregation() != null && !request.aggregation().isBlank()) {
            rule.setAggregation(request.aggregation().trim());
        }
        if (request.scenarioTypes() != null) {
            rule.setScenarioTypes(jsonService.toJson(request.scenarioTypes()));
        }
        if (request.impactMode() != null && !request.impactMode().isBlank()) {
            rule.setImpactMode(request.impactMode().trim().toUpperCase(java.util.Locale.ROOT));
        }
        if (request.impactWeightFactor() != null) {
            rule.setImpactWeightFactor(request.impactWeightFactor());
        }
        if (request.normalizationEnabled() != null) {
            rule.setNormalizationEnabled(request.normalizationEnabled());
        }
        if (request.normalizationOverride() != null) {
            rule.setNormalizationOverride(blankToNull(request.normalizationOverride()));
        }
        if (request.hardGateAction() != null && !request.hardGateAction().isBlank()) {
            rule.setHardGateAction(hardGateAction(request.hardGateAction(), rule.getGateMode()));
            rule.setGateMode(gateMode(rule.getGateMode(), rule.getHardGateAction()));
        }
        if (request.severity() != null && !request.severity().isBlank()) {
            rule.setSeverity(severity(request.severity(), rule.isHardGate()));
        }
        if (request.escalationTarget() != null) {
            rule.setEscalationTarget(blankToNull(request.escalationTarget()));
        }
        if (request.escalationPolicy() != null) {
            rule.setEscalationPolicy(blankToNull(request.escalationPolicy()));
        }
        if (request.escalationSlaMinutes() != null) {
            rule.setEscalationSlaMinutes(request.escalationSlaMinutes());
        }
        if (request.weightPercent() != null) {
            rule.setWeightPercent(request.weightPercent());
        }
    }

    private void applyGroupBulkPatch(
            AgentOpsEvaluationModelGroupRule rule,
            EvaluationModelGroupRulesBulkUpdateRequest request
    ) {
        if (request.included() != null) {
            rule.setIncluded(request.included());
        }
        if (request.hardGate() != null) {
            rule.setHardGate(request.hardGate());
        }
        if (request.aggregation() != null && !request.aggregation().isBlank()) {
            rule.setAggregation(request.aggregation().trim());
        }
        if (request.scenarioTypes() != null) {
            rule.setScenarioTypes(jsonService.toJson(request.scenarioTypes()));
        }
        if (request.impactMode() != null && !request.impactMode().isBlank()) {
            rule.setImpactMode(request.impactMode().trim().toUpperCase(java.util.Locale.ROOT));
        }
        if (request.impactWeightFactor() != null) {
            rule.setImpactWeightFactor(request.impactWeightFactor());
        }
        if (request.normalizationEnabled() != null) {
            rule.setNormalizationEnabled(request.normalizationEnabled());
        }
        if (request.normalizationOverride() != null) {
            rule.setNormalizationOverride(blankToNull(request.normalizationOverride()));
        }
        if (request.hardGateAction() != null && !request.hardGateAction().isBlank()) {
            rule.setHardGateAction(hardGateAction(request.hardGateAction(), rule.getGateMode()));
            rule.setGateMode(gateMode(rule.getGateMode(), rule.getHardGateAction()));
        }
        if (request.severity() != null && !request.severity().isBlank()) {
            rule.setSeverity(severity(request.severity(), rule.isHardGate()));
        }
        if (request.escalationTarget() != null) {
            rule.setEscalationTarget(blankToNull(request.escalationTarget()));
        }
        if (request.escalationPolicy() != null) {
            rule.setEscalationPolicy(blankToNull(request.escalationPolicy()));
        }
        if (request.escalationSlaMinutes() != null) {
            rule.setEscalationSlaMinutes(request.escalationSlaMinutes());
        }
        if (request.weightPercent() != null) {
            rule.setWeightPercent(request.weightPercent());
        }
    }

    private String defaultString(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private String gateMode(String value) {
        if (value == null || value.isBlank()) {
            return "blocking";
        }
        String normalized = value.trim().toLowerCase(java.util.Locale.ROOT);
        if ("conditional".equals(normalized) || "warning".equals(normalized)) {
            return normalized;
        }
        return "blocking";
    }

    private String gateMode(String gateMode, String action) {
        if (action != null && !action.isBlank()) {
            String normalizedAction = action.trim().toLowerCase(java.util.Locale.ROOT);
            if ("review".equals(normalizedAction)) {
                return "conditional";
            }
            if ("escalate".equals(normalizedAction)) {
                return "warning";
            }
            return "blocking";
        }
        return gateMode(gateMode);
    }

    private String hardGateAction(String action, String gateMode) {
        if (action != null && !action.isBlank()) {
            String normalizedAction = action.trim().toLowerCase(java.util.Locale.ROOT);
            if ("block".equals(normalizedAction)
                    || "review".equals(normalizedAction)
                    || "fail".equals(normalizedAction)
                    || "escalate".equals(normalizedAction)) {
                return normalizedAction;
            }
        }
        String normalizedGate = gateMode(gateMode);
        if ("conditional".equals(normalizedGate)) {
            return "review";
        }
        if ("warning".equals(normalizedGate)) {
            return "escalate";
        }
        return "block";
    }

    private String severity(String value, boolean hardGate) {
        if (value != null && !value.isBlank()) {
            String normalized = value.trim().toLowerCase(java.util.Locale.ROOT);
            if ("critical".equals(normalized) || "high".equals(normalized) || "medium".equals(normalized) || "low".equals(normalized)) {
                return normalized;
            }
        }
        return hardGate ? "critical" : "medium";
    }

    private String policyScope(String value) {
        if (value == null || value.isBlank()) {
            return "all_projects";
        }
        String normalized = value.trim().toLowerCase(java.util.Locale.ROOT).replace('-', '_');
        if ("current_project".equals(normalized) || "selected_projects".equals(normalized) || "all_projects".equals(normalized)) {
            return normalized;
        }
        return "all_projects";
    }

    private String responseLanguage(String value) {
        return value == null || value.isBlank() ? "any" : value.trim();
    }

    private String profileKind(String value) {
        if (value == null || value.isBlank()) {
            return "profile";
        }
        String normalized = value.trim().toLowerCase(java.util.Locale.ROOT);
        if ("template".equals(normalized) || "profile".equals(normalized)) {
            return normalized;
        }
        return "profile";
    }

    private String profileCode(String value, String name) {
        if (value != null && !value.isBlank()) {
            return value.trim().toLowerCase(java.util.Locale.ROOT).replace(' ', '-');
        }
        if (name == null || name.isBlank()) {
            return "custom-profile";
        }
        String normalized = name.trim()
                .toLowerCase(java.util.Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("(^-|-$)", "");
        return normalized.isBlank() ? "custom-profile" : normalized;
    }

    private String domainCode(String value) {
        if (value == null || value.isBlank()) {
            return "universal";
        }
        return value.trim().toLowerCase(java.util.Locale.ROOT);
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String nextDraftVersionName() {
        return "draft-" + OffsetDateTime.now(ZoneOffset.UTC).toEpochSecond();
    }
}
