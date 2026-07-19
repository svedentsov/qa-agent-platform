package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.NormalizationWorkbenchSaveRequest;
import com.svedentsov.qa.agentops.api.dto.request.NormalizationWorkbenchSimulationRequest;
import com.svedentsov.qa.agentops.api.dto.request.ScoringSimulationRequest;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelRuleResponse;
import com.svedentsov.qa.agentops.api.dto.response.NormalizationWorkbenchResponse;
import com.svedentsov.qa.agentops.api.dto.response.NormalizationWorkbenchSimulationResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModel;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelGroupRule;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelMetricRule;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelGroupRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelMetricRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsMetricResult;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import com.svedentsov.qa.agentops.domain.rawsignal.entity.AgentOpsRawSignal;
import com.svedentsov.qa.agentops.domain.rawsignal.entity.AgentOpsRawSignalMetricLink;
import com.svedentsov.qa.agentops.domain.rawsignal.repository.AgentOpsRawSignalMetricLinkRepository;
import com.svedentsov.qa.agentops.domain.rawsignal.repository.AgentOpsRawSignalRepository;
import com.svedentsov.qa.agentops.domain.scoring.model.MetricDirection;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoreVerdictThresholds;
import com.svedentsov.qa.agentops.domain.scoring.service.MetricNormalizationService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class NormalizationWorkbenchService {

    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final BigDecimal ONE = BigDecimal.ONE;
    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);
    private static final int DEFAULT_DISTRIBUTION_DAYS = 30;
    private static final int DISTRIBUTION_LIMIT_PER_METRIC = 120;
    private static final int HISTOGRAM_BINS = 12;

    private final AgentOpsEvaluationModelRepository modelRepository;
    private final AgentOpsEvaluationModelVersionRepository versionRepository;
    private final AgentOpsEvaluationModelMetricRuleRepository ruleRepository;
    private final AgentOpsEvaluationModelGroupRuleRepository groupRuleRepository;
    private final AgentOpsRawSignalMetricLinkRepository signalMetricLinkRepository;
    private final AgentOpsRawSignalRepository rawSignalRepository;
    private final AgentOpsMetricResultRepository metricResultRepository;
    private final EvaluationModelQueryService queryService;
    private final ScoringSimulationService scoringSimulationService;
    private final NormalizationFormulaFormatter formulaFormatter;
    private final MetricNormalizationService normalizationService;
    private final ScoreVerdictThresholdService verdictThresholdService;
    private final AgentOpsAuditService auditService;
    private final MetricsHubSnapshotService metricsHubSnapshotService;
    private final AgentOpsActorResolver actorResolver;

    public Mono<NormalizationWorkbenchResponse> getWorkbench(
            UUID modelVersionId,
            UUID projectId,
            int distributionDays
    ) {
        int safeDistributionDays = distributionDays <= 0 ? DEFAULT_DISTRIBUTION_DAYS : distributionDays;
        return resolveVersion(modelVersionId, projectId)
                .flatMap(version -> {
                    Mono<AgentOpsEvaluationModel> modelMono = modelRepository.findById(version.getModelId())
                            .switchIfEmpty(Mono.error(new IllegalArgumentException("Модель оценки не найдена: " + version.getModelId())));
                    Mono<List<EvaluationModelRuleResponse>> rulesMono = ruleRepository.findByModelVersionIdAndIncludedTrueOrderBySortOrderAsc(version.getId())
                            .collectList()
                            .flatMap(queryService::mapRules)
                            .cache();
                    Mono<Map<UUID, SignalMetadata>> signalsMono = rulesMono.flatMap(this::loadSignalMetadata);
                    Mono<List<NormalizationWorkbenchResponse.DistributionDto>> distributionsMono = rulesMono.flatMap(rules ->
                            loadDistributions(version.getId(), projectId, safeDistributionDays, rules));
                    Mono<List<NormalizationWorkbenchResponse.VersionOptionDto>> versionsMono = versionRepository.findByModelIdOrderByCreatedAtDesc(version.getModelId())
                            .map(candidate -> mapVersionOption(candidate, version.getId()))
                            .collectList();

                    return Mono.zip(modelMono, rulesMono, signalsMono, distributionsMono, versionsMono)
                            .map(tuple -> buildResponse(
                                    tuple.getT1(),
                                    version,
                                    tuple.getT2(),
                                    tuple.getT3(),
                                    tuple.getT4(),
                                    tuple.getT5()
                            ));
                });
    }

    public Mono<NormalizationWorkbenchSimulationResponse> simulate(NormalizationWorkbenchSimulationRequest request) {
        if (request == null || request.modelVersionId() == null) {
            return Mono.error(new IllegalArgumentException("Версия модели оценки обязательна для проверки нормализации"));
        }
        ScoringSimulationRequest scoringRequest = ScoringSimulationRequest.builder()
                .projectId(request.projectId())
                .agentName(request.agentName())
                .agentLevel(request.agentLevel())
                .runId(request.runId())
                .metricValues(request.metricValues() == null ? Map.of() : request.metricValues())
                .collectMissingValues(false)
                .includeDecisionSummary(true)
                .includeFormulaExplanation(true)
                .createdBy(request.createdBy())
                .build();
        return scoringSimulationService.simulate(request.modelVersionId(), scoringRequest)
                .map(this::mapSimulation);
    }

    public Mono<NormalizationWorkbenchResponse> save(NormalizationWorkbenchSaveRequest request) {
        if (request == null || request.modelVersionId() == null) {
            return Mono.error(new IllegalArgumentException("Версия модели оценки обязательна для сохранения нормализации"));
        }
        if (request.rules() == null || request.rules().isEmpty()) {
            return Mono.error(new IllegalArgumentException("Нет правил нормализации для сохранения"));
        }
        int safeDistributionDays = request.distributionDays() == null || request.distributionDays() <= 0
                ? DEFAULT_DISTRIBUTION_DAYS
                : request.distributionDays();
        return actorResolver.resolve(request.updatedBy())
                .flatMap(actor -> versionRepository.findById(request.modelVersionId())
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Версия модели оценки не найдена: " + request.modelVersionId())))
                .flatMap(version -> saveIntoMutableVersion(version, request, actor))
                .flatMap(savedVersion -> auditService.record(
                                null,
                                "evaluation_model_version",
                                savedVersion.getId(),
                                "update_normalization",
                                actor,
                                auditDetails(request, savedVersion)
                        )
                        .then(metricsHubSnapshotService.invalidateAll())
                        .then(getWorkbench(savedVersion.getId(), request.projectId(), safeDistributionDays))));
    }

    private Mono<AgentOpsEvaluationModelVersion> resolveVersion(UUID modelVersionId, UUID projectId) {
        if (modelVersionId != null) {
            return versionRepository.findById(modelVersionId)
                    .switchIfEmpty(Mono.error(new IllegalArgumentException("Версия модели оценки не найдена: " + modelVersionId)));
        }
        return versionRepository.findDefaultPublished(projectId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Опубликованная модель оценки не найдена")));
    }

    private Mono<AgentOpsEvaluationModelVersion> saveIntoMutableVersion(
            AgentOpsEvaluationModelVersion version,
            NormalizationWorkbenchSaveRequest request,
            String actor
    ) {
        if ("published".equalsIgnoreCase(version.getStatus())) {
            return clonePublishedVersionAndSave(version, request, actor);
        }
        return ruleRepository.findByModelVersionIdOrderBySortOrderAsc(version.getId())
                .collectList()
                .flatMap(rules -> {
                    applyPatches(rulesByCurrentId(rules), request.rules());
                    return ruleRepository.saveAll(rules)
                            .then(Mono.just(version));
                });
    }

    private Mono<AgentOpsEvaluationModelVersion> clonePublishedVersionAndSave(
            AgentOpsEvaluationModelVersion sourceVersion,
            NormalizationWorkbenchSaveRequest request,
            String actor
    ) {
        Mono<List<AgentOpsEvaluationModelMetricRule>> metricRulesMono = ruleRepository
                .findByModelVersionIdOrderBySortOrderAsc(sourceVersion.getId())
                .collectList();
        Mono<List<AgentOpsEvaluationModelGroupRule>> groupRulesMono = groupRuleRepository
                .findByModelVersionIdOrderBySortOrderAsc(sourceVersion.getId())
                .collectList();
        return Mono.zip(metricRulesMono, groupRulesMono)
                .flatMap(tuple -> {
                    AgentOpsEvaluationModelVersion draft = AgentOpsEvaluationModelVersion.builder()
                            .modelId(sourceVersion.getModelId())
                            .sourceVersionId(sourceVersion.getId())
                            .version(draftVersionName(sourceVersion.getVersion()))
                            .status("draft")
                            .formula(sourceVersion.getFormula())
                            .normalizationConfig(sourceVersion.getNormalizationConfig())
                            .verdictThresholds(sourceVersion.getVerdictThresholds())
                            .createdBy(actor)
                            .build();
                    return versionRepository.save(draft)
                            .flatMap(savedDraft -> {
                                Map<UUID, AgentOpsEvaluationModelMetricRule> copiedRulesBySourceId =
                                        copyMetricRulesBySourceId(tuple.getT1(), savedDraft.getId());
                                applyPatches(copiedRulesBySourceId, request.rules());
                                List<AgentOpsEvaluationModelGroupRule> copiedGroupRules = copyGroupRules(tuple.getT2(), savedDraft.getId());
                                return groupRuleRepository.saveAll(copiedGroupRules)
                                        .thenMany(ruleRepository.saveAll(copiedRulesBySourceId.values()))
                                        .then(updateModelDraftVersion(savedDraft))
                                        .thenReturn(savedDraft);
                            });
                });
    }

    private Mono<AgentOpsEvaluationModel> updateModelDraftVersion(AgentOpsEvaluationModelVersion draft) {
        return modelRepository.findById(draft.getModelId())
                .flatMap(model -> {
                    model.setDraftVersionId(draft.getId());
                    model.setStatus("draft");
                    return modelRepository.save(model);
                });
    }

    private Map<UUID, AgentOpsEvaluationModelMetricRule> rulesByCurrentId(List<AgentOpsEvaluationModelMetricRule> rules) {
        Map<UUID, AgentOpsEvaluationModelMetricRule> result = new LinkedHashMap<>();
        for (AgentOpsEvaluationModelMetricRule rule : rules) {
            if (rule.getId() != null) {
                result.put(rule.getId(), rule);
            }
        }
        return result;
    }

    private Map<UUID, AgentOpsEvaluationModelMetricRule> copyMetricRulesBySourceId(
            List<AgentOpsEvaluationModelMetricRule> sourceRules,
            UUID targetVersionId
    ) {
        Map<UUID, AgentOpsEvaluationModelMetricRule> result = new LinkedHashMap<>();
        for (AgentOpsEvaluationModelMetricRule source : sourceRules) {
            if (source.getId() != null) {
                result.put(source.getId(), copyMetricRule(source, targetVersionId));
            }
        }
        return result;
    }

    private AgentOpsEvaluationModelMetricRule copyMetricRule(AgentOpsEvaluationModelMetricRule source, UUID targetVersionId) {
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

    private List<AgentOpsEvaluationModelGroupRule> copyGroupRules(
            List<AgentOpsEvaluationModelGroupRule> sourceRules,
            UUID targetVersionId
    ) {
        return sourceRules.stream()
                .map(source -> AgentOpsEvaluationModelGroupRule.builder()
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
                        .build())
                .toList();
    }

    private void applyPatches(
            Map<UUID, AgentOpsEvaluationModelMetricRule> rulesById,
            List<NormalizationWorkbenchSaveRequest.MetricRulePatch> patches
    ) {
        Set<UUID> applied = new HashSet<>();
        for (NormalizationWorkbenchSaveRequest.MetricRulePatch patch : patches) {
            if (patch.ruleId() == null) {
                throw new IllegalArgumentException("Каждое правило нормализации должно содержать ruleId");
            }
            AgentOpsEvaluationModelMetricRule rule = rulesById.get(patch.ruleId());
            if (rule == null) {
                throw new IllegalArgumentException("Правило нормализации не найдено: " + patch.ruleId());
            }
            applyPatch(rule, patch);
            applied.add(patch.ruleId());
        }
        if (applied.size() != patches.size()) {
            throw new IllegalArgumentException("В запросе сохранения есть повторяющиеся ruleId");
        }
    }

    private void applyPatch(
            AgentOpsEvaluationModelMetricRule rule,
            NormalizationWorkbenchSaveRequest.MetricRulePatch patch
    ) {
        if (patch.minValue() != null) {
            rule.setMinValue(patch.minValue());
        }
        if (patch.targetValue() != null) {
            rule.setTargetValue(patch.targetValue());
        }
        if (patch.warnThreshold() != null) {
            rule.setWarnThreshold(patch.warnThreshold());
        }
        if (patch.failThreshold() != null) {
            rule.setFailThreshold(patch.failThreshold());
        }
        if (patch.weightPercent() != null) {
            rule.setWeightPercent(patch.weightPercent());
        }
        if (patch.normalizationEnabled() != null) {
            rule.setNormalizationEnabled(patch.normalizationEnabled());
        }
        if (patch.normalizationOverride() != null) {
            rule.setNormalizationOverride(blankToNull(patch.normalizationOverride()));
        }
    }

    private Map<String, Object> auditDetails(
            NormalizationWorkbenchSaveRequest request,
            AgentOpsEvaluationModelVersion savedVersion
    ) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("rulesCount", request.rules().size());
        details.put("modelVersionId", savedVersion.getId().toString());
        if (!savedVersion.getId().equals(request.modelVersionId())) {
            details.put("sourceVersionId", request.modelVersionId().toString());
            details.put("draftCreated", true);
        }
        return details;
    }

    private String draftVersionName(String sourceVersion) {
        String base = sourceVersion == null || sourceVersion.isBlank() ? "draft" : sourceVersion.trim().replaceAll("\\s+", "-");
        return base + "-draft-" + OffsetDateTime.now(ZoneOffset.UTC).toEpochSecond();
    }

    private NormalizationWorkbenchResponse buildResponse(
            AgentOpsEvaluationModel model,
            AgentOpsEvaluationModelVersion version,
            List<EvaluationModelRuleResponse> rules,
            Map<UUID, SignalMetadata> signalMetadata,
            List<NormalizationWorkbenchResponse.DistributionDto> distributions,
            List<NormalizationWorkbenchResponse.VersionOptionDto> versions
    ) {
        Map<String, NormalizationWorkbenchResponse.DistributionDto> distributionByMetric = distributions.stream()
                .collect(Collectors.toMap(
                        NormalizationWorkbenchResponse.DistributionDto::metricCode,
                        Function.identity(),
                        (left, right) -> left,
                        LinkedHashMap::new
                ));
        List<NormalizationWorkbenchResponse.MetricRowDto> rows = new ArrayList<>();
        for (int i = 0; i < rules.size(); i++) {
            EvaluationModelRuleResponse rule = rules.get(i);
            rows.add(mapRow(i + 1, rule, signalMetadata.get(rule.metricId()), distributionByMetric.get(rule.metricCode())));
        }
        ScoreSummaryDraft scoreDraft = scoreSummaryFromRows(rows, verdictThresholdService.resolve(version.getVerdictThresholds()));
        return NormalizationWorkbenchResponse.builder()
                .modelId(model.getId())
                .modelName(model.getName())
                .modelVersionId(version.getId())
                .modelVersion(version.getVersion())
                .versionStatus(version.getStatus())
                .formula(version.getFormula())
                .generatedAt(OffsetDateTime.now(ZoneOffset.UTC))
                .versions(versions)
                .rows(rows)
                .distributions(distributions)
                .scoreSummary(NormalizationWorkbenchResponse.ScoreSummaryDto.builder()
                        .totalScore(scoreDraft.totalScore())
                        .totalScoreRatio(toRatio(scoreDraft.totalScore()))
                        .verdict(scoreDraft.verdict())
                        .title(scoreTitle(scoreDraft.verdict()))
                        .message(scoreMessage(scoreDraft.verdict()))
                        .hardGatesPassed(0)
                        .hardGatesTotal((int) rows.stream().filter(NormalizationWorkbenchResponse.MetricRowDto::hardGate).count())
                        .topNegativeContributors(List.of())
                        .build())
                .formulaGuide(formulaGuide(version))
                .summary(summary(rows, distributions))
                .build();
    }

    private NormalizationWorkbenchResponse.MetricRowDto mapRow(
            int index,
            EvaluationModelRuleResponse rule,
            SignalMetadata signal,
            NormalizationWorkbenchResponse.DistributionDto distribution
    ) {
        BigDecimal exampleValue = exampleValue(rule, distribution);
        BigDecimal normalizedRatio = normalizeExample(rule, exampleValue);
        BigDecimal normalizedPercent = toPercent(normalizedRatio);
        BigDecimal contribution = normalizedRatio == null
                ? null
                : normalizedRatio.multiply(valueOrZero(rule.weightPercent())).setScale(4, RoundingMode.HALF_UP);
        NormalizationWorkbenchResponse.ControlRangeDto controlRange = controlRange(rule, exampleValue);
        String strategy = formulaFormatter.strategy(rule);
        return NormalizationWorkbenchResponse.MetricRowDto.builder()
                .index(index)
                .ruleId(rule.id())
                .metricId(rule.metricId())
                .groupId(rule.groupId())
                .metricCode(rule.metricCode())
                .metricName(rule.metricName())
                .metricDescription(rule.metricDescription())
                .rawSignalCode(signal == null ? null : signal.signalCode())
                .rawSignalName(signal == null ? null : signal.signalName())
                .rawSignalRole(signal == null ? null : signal.role())
                .rawSignalConfidence(signal == null ? null : signal.confidence())
                .unit(rule.metricUnit())
                .direction(rule.metricDirection())
                .directionLabel(formulaFormatter.directionLabel(rule.metricDirection()))
                .normalization(strategy)
                .normalizationLabel(formulaFormatter.label(strategy))
                .displayFormula(formulaFormatter.displayFormula(rule))
                .minBound(minBound(rule))
                .targetValue(rule.targetValue())
                .warnThreshold(rule.warnThreshold())
                .failThreshold(rule.failThreshold())
                .maxBound(maxBound(rule))
                .clampEnabled(formulaFormatter.clampEnabled())
                .invertEnabled(formulaFormatter.invertEnabled(rule))
                .weightPercent(rule.weightPercent())
                .exampleRawValue(exampleValue)
                .normalizedScoreExample(normalizedPercent)
                .contributionExample(contribution)
                .status(statusFor(rule, exampleValue))
                .groupCode(rule.groupCode())
                .groupName(rule.groupName())
                .groupColor(rule.groupColor())
                .impactMode(rule.impactMode())
                .hardGate(rule.hardGate())
                .gateMode(rule.gateMode())
                .hardGateAction(rule.hardGateAction())
                .included(rule.included())
                .sortOrder(rule.sortOrder())
                .controlRange(controlRange)
                .build();
    }

    private Mono<Map<UUID, SignalMetadata>> loadSignalMetadata(List<EvaluationModelRuleResponse> rules) {
        List<UUID> metricIds = rules.stream()
                .map(EvaluationModelRuleResponse::metricId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (metricIds.isEmpty()) {
            return Mono.just(Map.of());
        }
        return signalMetricLinkRepository.findByMetricIds(metricIds.toArray(UUID[]::new))
                .collectList()
                .flatMap(links -> {
                    List<UUID> signalIds = links.stream()
                            .map(AgentOpsRawSignalMetricLink::getSignalId)
                            .filter(Objects::nonNull)
                            .distinct()
                            .toList();
                    if (signalIds.isEmpty()) {
                        return Mono.just(Map.<UUID, SignalMetadata>of());
                    }
                    return rawSignalRepository.findAllById(signalIds)
                            .collectMap(AgentOpsRawSignal::getId, Function.identity())
                            .map(signals -> signalsByMetric(links, signals));
                });
    }

    private Map<UUID, SignalMetadata> signalsByMetric(
            List<AgentOpsRawSignalMetricLink> links,
            Map<UUID, AgentOpsRawSignal> signals
    ) {
        Map<UUID, SignalMetadata> result = new LinkedHashMap<>();
        links.stream()
                .sorted(Comparator
                        .comparing((AgentOpsRawSignalMetricLink link) -> roleRank(link.getRole()))
                        .thenComparing(link -> valueOrZero(link.getConfidence()), Comparator.reverseOrder()))
                .forEach(link -> {
                    AgentOpsRawSignal signal = signals.get(link.getSignalId());
                    if (signal == null || link.getMetricId() == null) {
                        return;
                    }
                    result.putIfAbsent(link.getMetricId(), new SignalMetadata(
                            signal.getCode(),
                            signal.getDisplayName(),
                            link.getRole(),
                            link.getConfidence()
                    ));
                });
        return result;
    }

    private int roleRank(String role) {
        if (role == null) {
            return 10;
        }
        String normalized = role.trim().toLowerCase(Locale.ROOT);
        if ("primary".equals(normalized) || "source".equals(normalized)) {
            return 0;
        }
        if ("derived".equals(normalized)) {
            return 1;
        }
        return 5;
    }

    private Mono<List<NormalizationWorkbenchResponse.DistributionDto>> loadDistributions(
            UUID modelVersionId,
            UUID projectId,
            int distributionDays,
            List<EvaluationModelRuleResponse> rules
    ) {
        OffsetDateTime periodStart = OffsetDateTime.now(ZoneOffset.UTC).minusDays(distributionDays);
        return Flux.fromIterable(rules)
                .filter(rule -> rule.metricCode() != null && !rule.metricCode().isBlank())
                .flatMap(rule -> metricResultRepository.findDistributionSamples(
                                rule.metricCode(),
                                modelVersionId,
                                projectId,
                                periodStart,
                                DISTRIBUTION_LIMIT_PER_METRIC
                        )
                        .collectList()
                        .map(samples -> buildDistribution(rule, samples)))
                .collectList();
    }

    private NormalizationWorkbenchResponse.DistributionDto buildDistribution(
            EvaluationModelRuleResponse rule,
            List<AgentOpsMetricResult> samples
    ) {
        List<BigDecimal> values = samples.stream()
                .map(AgentOpsMetricResult::getRawValue)
                .filter(Objects::nonNull)
                .sorted()
                .toList();
        if (values.isEmpty()) {
            return NormalizationWorkbenchResponse.DistributionDto.builder()
                    .metricCode(rule.metricCode())
                    .metricName(rule.metricName())
                    .unit(rule.metricUnit())
                    .empty(true)
                    .sampleCount(0)
                    .bins(List.of())
                    .build();
        }
        BigDecimal min = values.get(0);
        BigDecimal max = values.get(values.size() - 1);
        return NormalizationWorkbenchResponse.DistributionDto.builder()
                .metricCode(rule.metricCode())
                .metricName(rule.metricName())
                .unit(rule.metricUnit())
                .empty(false)
                .sampleCount(values.size())
                .min(min)
                .max(max)
                .p50(percentile(values, new BigDecimal("0.50")))
                .p95(percentile(values, new BigDecimal("0.95")))
                .bins(histogram(values, min, max))
                .build();
    }

    private List<NormalizationWorkbenchResponse.DistributionBinDto> histogram(
            List<BigDecimal> values,
            BigDecimal min,
            BigDecimal max
    ) {
        if (values.isEmpty()) {
            return List.of();
        }
        if (min.compareTo(max) == 0) {
            return List.of(NormalizationWorkbenchResponse.DistributionBinDto.builder()
                    .start(min)
                    .end(max)
                    .count(values.size())
                    .build());
        }
        BigDecimal width = max.subtract(min).divide(BigDecimal.valueOf(HISTOGRAM_BINS), 10, RoundingMode.HALF_UP);
        long[] counts = new long[HISTOGRAM_BINS];
        for (BigDecimal value : values) {
            int index = value.subtract(min).divide(width, 0, RoundingMode.DOWN).intValue();
            if (index >= HISTOGRAM_BINS) {
                index = HISTOGRAM_BINS - 1;
            }
            if (index < 0) {
                index = 0;
            }
            counts[index]++;
        }
        List<NormalizationWorkbenchResponse.DistributionBinDto> bins = new ArrayList<>();
        for (int i = 0; i < HISTOGRAM_BINS; i++) {
            BigDecimal start = min.add(width.multiply(BigDecimal.valueOf(i))).setScale(6, RoundingMode.HALF_UP).stripTrailingZeros();
            BigDecimal end = i == HISTOGRAM_BINS - 1
                    ? max
                    : min.add(width.multiply(BigDecimal.valueOf(i + 1))).setScale(6, RoundingMode.HALF_UP).stripTrailingZeros();
            bins.add(NormalizationWorkbenchResponse.DistributionBinDto.builder()
                    .start(start)
                    .end(end)
                    .count(counts[i])
                    .build());
        }
        return bins;
    }

    private BigDecimal percentile(List<BigDecimal> sortedValues, BigDecimal percentile) {
        int size = sortedValues.size();
        if (size == 0) {
            return null;
        }
        int index = percentile.multiply(BigDecimal.valueOf(size))
                .setScale(0, RoundingMode.CEILING)
                .intValue() - 1;
        index = Math.max(0, Math.min(index, size - 1));
        return sortedValues.get(index);
    }

    private NormalizationWorkbenchSimulationResponse mapSimulation(ScoringSimulationResponse response) {
        Map<String, NormalizationWorkbenchSimulationResponse.MetricSimulationDto> metrics = response.metricScores() == null
                ? Map.of()
                : response.metricScores().stream()
                .filter(metric -> metric.metricCode() != null)
                .collect(Collectors.toMap(
                        ScoringSimulationResponse.MetricScoreDto::metricCode,
                        metric -> NormalizationWorkbenchSimulationResponse.MetricSimulationDto.builder()
                                .metricId(metric.metricId())
                                .metricCode(metric.metricCode())
                                .metricName(metric.metricName())
                                .rawValue(metric.rawValue())
                                .normalizedScore(toPercent(metric.normalizedScore()))
                                .normalizedScoreRatio(metric.normalizedScore())
                                .weightPercent(metric.weightPercent())
                                .effectiveWeightPercent(metric.effectiveWeightPercent())
                                .contribution(metric.contribution())
                                .status(metric.status())
                                .reason(metric.reason())
                                .hardGate(metric.hardGate())
                                .build(),
                        (left, right) -> left,
                        LinkedHashMap::new
                ));
        String verdict = response.verdict();
        return NormalizationWorkbenchSimulationResponse.builder()
                .modelVersionId(response.modelVersionId())
                .totalScore(response.totalScore())
                .totalScoreRatio(response.totalScoreRatio())
                .verdict(verdict)
                .title(scoreTitle(verdict))
                .message(scoreMessage(verdict))
                .metrics(metrics)
                .hardGateResults(response.hardGateResults() == null ? List.of() : response.hardGateResults())
                .summary(response.summary())
                .decisionSummary(response.decisionSummary())
                .formulaExplanation(response.formulaExplanation())
                .build();
    }

    private NormalizationWorkbenchResponse.VersionOptionDto mapVersionOption(
            AgentOpsEvaluationModelVersion candidate,
            UUID selectedVersionId
    ) {
        return NormalizationWorkbenchResponse.VersionOptionDto.builder()
                .id(candidate.getId())
                .version(candidate.getVersion())
                .status(candidate.getStatus())
                .selected(candidate.getId().equals(selectedVersionId))
                .publishedAt(candidate.getPublishedAt())
                .createdAt(candidate.getCreatedAt())
                .build();
    }

    private NormalizationWorkbenchResponse.ControlRangeDto controlRange(
            EvaluationModelRuleResponse rule,
            BigDecimal defaultValue
    ) {
        BigDecimal min = minBound(rule);
        BigDecimal max = maxBound(rule);
        if (min == null) {
            min = ZERO;
        }
        if (max == null || max.compareTo(min) <= 0) {
            BigDecimal base = firstNonNull(rule.failThreshold(), rule.targetValue(), BigDecimal.ONE);
            max = base.abs().max(BigDecimal.ONE);
            if (max.compareTo(min) <= 0) {
                max = min.add(BigDecimal.ONE);
            }
        }
        BigDecimal step = stepFor(min, max, rule.metricUnit());
        return NormalizationWorkbenchResponse.ControlRangeDto.builder()
                .min(min)
                .max(max)
                .step(step)
                .defaultValue(defaultValue == null ? min : defaultValue)
                .build();
    }

    private BigDecimal minBound(EvaluationModelRuleResponse rule) {
        if (isBoolean(rule)) {
            return ZERO;
        }
        if (rule.minValue() != null) {
            return rule.minValue();
        }
        if (isHigherBetter(rule) && rule.failThreshold() != null) {
            return rule.failThreshold();
        }
        return ZERO;
    }

    private BigDecimal maxBound(EvaluationModelRuleResponse rule) {
        if (isBoolean(rule)) {
            return ONE;
        }
        if (isHigherBetter(rule)) {
            return firstNonNull(rule.targetValue(), rule.warnThreshold(), rule.failThreshold(), BigDecimal.ONE);
        }
        if (isTargetRange(rule)) {
            BigDecimal upper = firstNonNull(rule.failThreshold(), rule.targetValue(), BigDecimal.ONE);
            BigDecimal target = firstNonNull(rule.targetValue(), upper);
            BigDecimal distance = upper.subtract(target).abs();
            return upper.add(distance.compareTo(ZERO) == 0 ? ONE : distance);
        }
        return firstNonNull(rule.failThreshold(), rule.warnThreshold(), rule.targetValue(), BigDecimal.ONE);
    }

    private BigDecimal exampleValue(
            EvaluationModelRuleResponse rule,
            NormalizationWorkbenchResponse.DistributionDto distribution
    ) {
        if (distribution != null && distribution.p50() != null) {
            return distribution.p50();
        }
        if (isBoolean(rule)) {
            return ONE;
        }
        if (isHigherBetter(rule)) {
            BigDecimal lower = minBound(rule);
            BigDecimal target = rule.targetValue();
            if (lower != null && target != null && target.compareTo(lower) > 0) {
                return lower.add(target.subtract(lower).multiply(new BigDecimal("0.75"))).setScale(6, RoundingMode.HALF_UP).stripTrailingZeros();
            }
            return firstNonNull(target, rule.warnThreshold(), rule.failThreshold(), ONE);
        }
        BigDecimal target = rule.targetValue();
        BigDecimal fail = rule.failThreshold();
        if (target != null && fail != null && fail.compareTo(target) > 0) {
            return target.add(fail.subtract(target).multiply(new BigDecimal("0.25"))).setScale(6, RoundingMode.HALF_UP).stripTrailingZeros();
        }
        return firstNonNull(target, rule.warnThreshold(), fail, ZERO);
    }

    private BigDecimal normalizeExample(EvaluationModelRuleResponse rule, BigDecimal value) {
        if (value == null) {
            return null;
        }
        try {
            MetricDirection direction = MetricDirection.fromCode(rule.metricDirection());
            String strategy = formulaFormatter.strategy(rule);
            return normalizationService.normalize(
                    value,
                    rule.minValue(),
                    rule.targetValue(),
                    rule.failThreshold(),
                    direction,
                    strategy
            );
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private String statusFor(EvaluationModelRuleResponse rule, BigDecimal value) {
        if (value == null) {
            return "no_data";
        }
        if (isLowerBetter(rule)) {
            if (rule.failThreshold() != null && value.compareTo(rule.failThreshold()) >= 0) {
                return "fail";
            }
            if (rule.warnThreshold() != null && value.compareTo(rule.warnThreshold()) >= 0) {
                return "warn";
            }
            return "pass";
        }
        if (isBoolean(rule)) {
            return value.compareTo(ZERO) > 0 ? "pass" : "fail";
        }
        if (rule.failThreshold() != null && value.compareTo(rule.failThreshold()) <= 0) {
            return "fail";
        }
        if (rule.warnThreshold() != null && value.compareTo(rule.warnThreshold()) <= 0) {
            return "warn";
        }
        return "pass";
    }

    private ScoreSummaryDraft scoreSummaryFromRows(
            List<NormalizationWorkbenchResponse.MetricRowDto> rows,
            ScoreVerdictThresholds thresholds
    ) {
        BigDecimal score = rows.stream()
                .filter(row -> row.normalizedScoreExample() != null)
                .map(row -> row.normalizedScoreExample()
                        .divide(ONE_HUNDRED, 6, RoundingMode.HALF_UP)
                        .multiply(valueOrZero(row.weightPercent())))
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .min(ONE_HUNDRED)
                .setScale(2, RoundingMode.HALF_UP);
        return new ScoreSummaryDraft(score, verdict(score, thresholds));
    }

    private String verdict(BigDecimal score, ScoreVerdictThresholds thresholds) {
        if (score == null) {
            return "no_data";
        }
        if (thresholds.excellentThreshold() != null && score.compareTo(thresholds.excellentThreshold()) >= 0) {
            return "excellent";
        }
        if (thresholds.targetThreshold() != null && score.compareTo(thresholds.targetThreshold()) >= 0) {
            return "target";
        }
        if (score.compareTo(thresholds.passThreshold()) >= 0) {
            return "pass";
        }
        if (score.compareTo(thresholds.warnThreshold()) >= 0) {
            return "warn";
        }
        return "fail";
    }

    private NormalizationWorkbenchResponse.FormulaGuideDto formulaGuide(AgentOpsEvaluationModelVersion version) {
        return NormalizationWorkbenchResponse.FormulaGuideDto.builder()
                .lowerIsBetterFormula("100 - ((x - мин.) / (макс. - мин.)) * 100")
                .higherIsBetterFormula("((x - мин.) / (макс. - мин.)) * 100")
                .targetRangeFormula("100 - расстояние(x, целевой_диапазон) / допустимое_отклонение * 100")
                .booleanFormula("x > 0 ? 100 : 0")
                .clampRule("После расчета значение обрезается к диапазону 0..100.")
                .invertRule("Инверсия применяется к стратегиям, где меньшее значение лучше, после обрезки.")
                .finalFormula(version.getFormula() == null || version.getFormula().isBlank()
                        ? "Итоговая оценка = Σ(нормализованная_оценка_i × эффективный_вес_i)"
                        : formulaLabel(version.getFormula()))
                .build();
    }

    private String formulaLabel(String formula) {
        if ("weighted_sum".equals(normalize(formula))) {
            return "взвешенная сумма";
        }
        return formula;
    }

    private NormalizationWorkbenchResponse.WorkbenchSummaryDto summary(
            List<NormalizationWorkbenchResponse.MetricRowDto> rows,
            List<NormalizationWorkbenchResponse.DistributionDto> distributions
    ) {
        BigDecimal totalWeight = rows.stream()
                .map(NormalizationWorkbenchResponse.MetricRowDto::weightPercent)
                .map(this::valueOrZero)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(3, RoundingMode.HALF_UP);
        return NormalizationWorkbenchResponse.WorkbenchSummaryDto.builder()
                .metricCount(rows.size())
                .normalizedMetricCount((int) rows.stream().filter(row -> row.normalization() != null && !row.normalization().isBlank()).count())
                .hardGateCount((int) rows.stream().filter(NormalizationWorkbenchResponse.MetricRowDto::hardGate).count())
                .totalWeightPercent(totalWeight)
                .hasDistributionData(distributions.stream().anyMatch(distribution -> !distribution.empty()))
                .build();
    }

    private BigDecimal stepFor(BigDecimal min, BigDecimal max, String unit) {
        if ("boolean".equalsIgnoreCase(unit)) {
            return ONE;
        }
        BigDecimal span = max.subtract(min).abs();
        if (span.compareTo(ONE) <= 0) {
            return new BigDecimal("0.01");
        }
        if (span.compareTo(BigDecimal.TEN) <= 0) {
            return new BigDecimal("0.1");
        }
        if (span.compareTo(ONE_HUNDRED) <= 0) {
            return ONE;
        }
        return BigDecimal.TEN;
    }

    private String scoreTitle(String verdict) {
        return switch (normalize(verdict)) {
            case "excellent" -> "Отличная нормализация";
            case "target", "pass" -> "Нормализация проходит";
            case "warn" -> "Есть слабые места";
            case "blocked" -> "Блокирующий порог нарушен";
            case "no_data" -> "Нет данных для расчета";
            default -> "Нужна настройка";
        };
    }

    private String scoreMessage(String verdict) {
        return switch (normalize(verdict)) {
            case "excellent" -> "Сырые значения хорошо приводятся к единой шкале 0-100.";
            case "target", "pass" -> "Итоговая оценка находится в рабочем диапазоне.";
            case "warn" -> "Часть метрик снижает итоговую оценку, проверьте границы и веса.";
            case "blocked" -> "Один из жестких порогов блокирует положительный результат.";
            case "no_data" -> "Передайте значения метрик или выберите запуск для проверки.";
            default -> "Проверьте формулы, диапазоны и направление метрик.";
        };
    }

    private boolean isHigherBetter(EvaluationModelRuleResponse rule) {
        return "higher_is_better".equals(normalize(rule.metricDirection()));
    }

    private boolean isLowerBetter(EvaluationModelRuleResponse rule) {
        return "lower_is_better".equals(normalize(rule.metricDirection()));
    }

    private boolean isTargetRange(EvaluationModelRuleResponse rule) {
        return "target_range".equals(normalize(rule.metricDirection()));
    }

    private boolean isBoolean(EvaluationModelRuleResponse rule) {
        return "boolean_pass".equals(normalize(rule.metricDirection()));
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT).replace('-', '_');
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private BigDecimal toPercent(BigDecimal ratio) {
        if (ratio == null) {
            return null;
        }
        return ratio.multiply(ONE_HUNDRED).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros();
    }

    private BigDecimal toRatio(BigDecimal score) {
        if (score == null) {
            return null;
        }
        return score.divide(ONE_HUNDRED, 4, RoundingMode.HALF_UP);
    }

    private BigDecimal valueOrZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    @SafeVarargs
    private final <T> T firstNonNull(T... values) {
        if (values == null) {
            return null;
        }
        for (T value : values) {
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private record SignalMetadata(
            String signalCode,
            String signalName,
            String role,
            BigDecimal confidence
    ) {
    }

    private record ScoreSummaryDraft(
            BigDecimal totalScore,
            String verdict
    ) {
    }
}
