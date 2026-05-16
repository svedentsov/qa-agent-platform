package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationProfileComparisonResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.application.mapper.ScoringSimulationResponseMapper;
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
import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsMetricResult;
import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsRunReadModelRepository;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import com.svedentsov.qa.agentops.domain.scoring.model.MetricDirection;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoreVerdictThresholds;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringGroupRule;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringMetricRule;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringResult;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringSettings;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import com.svedentsov.qa.agentops.domain.scoring.service.ScoringEngine;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsScenarioPackage;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsScenarioPackageRepository;
import lombok.Builder;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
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
public class EvaluationProfileComparisonService {

    private static final int MIN_PROFILES = 2;
    private static final int MAX_PROFILES = 3;
    private static final int AUTO_RUN_CANDIDATE_LIMIT = 16;
    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);
    private static final TypeReference<List<ScoringSimulationResponse.MetricScoreDto>> METRIC_SCORE_LIST =
            new TypeReference<>() {
            };
    private static final List<String> KEY_SCORE_METRICS = List.of(
            "policy_compliance",
            "accuracy",
            "hallucination_risk",
            "p95_latency_sec",
            "cost_per_run_usd"
    );

    private final AgentOpsEvaluationModelVersionRepository versionRepository;
    private final AgentOpsEvaluationModelRepository modelRepository;
    private final AgentOpsEvaluationProfileAgentTypeRepository agentTypeRepository;
    private final AgentOpsEvaluationRuleEnvironmentOverrideRepository overrideRepository;
    private final AgentOpsEvaluationModelMetricRuleRepository metricRuleRepository;
    private final AgentOpsEvaluationModelGroupRuleRepository groupRuleRepository;
    private final AgentOpsScorecardRepository scorecardRepository;
    private final AgentOpsMetricResultRepository metricResultRepository;
    private final AgentOpsRunReadModelRepository runReadModelRepository;
    private final AgentOpsScenarioPackageRepository scenarioPackageRepository;
    private final ScoringRuleResolver scoringRuleResolver;
    private final ScoringEngine scoringEngine;
    private final ScoringSimulationResponseMapper scoringResponseMapper;
    private final ScoreVerdictThresholdService verdictThresholdService;
    private final ScoringSettingsResolver scoringSettingsResolver;
    private final FormulaScoringService formulaScoringService;
    private final AgentOpsJsonService jsonService;

    public Mono<EvaluationProfileComparisonResponse> compare(
            UUID projectId,
            List<UUID> modelVersionIds,
            UUID baselineModelVersionId,
            UUID runId,
            String environment,
            boolean differencesOnly,
            boolean includeInactive
    ) {
        List<UUID> resolvedIds = normalizeModelVersionIds(modelVersionIds);
        UUID baselineId = baselineModelVersionId == null ? resolvedIds.get(0) : baselineModelVersionId;
        if (!resolvedIds.contains(baselineId)) {
            return Mono.error(new IllegalArgumentException("Базовая версия модели должна входить в выбранные версии"));
        }
        String normalizedEnvironment = blankToNull(environment);
        List<String> warnings = new ArrayList<>();

        return loadBundles(resolvedIds, normalizedEnvironment, includeInactive)
                .flatMap(bundles -> {
                    ProfileBundle baseline = bundles.stream()
                            .filter(bundle -> bundle.version().getId().equals(baselineId))
                            .findFirst()
                            .orElseThrow(() -> new IllegalArgumentException("Базовая версия модели не найдена: " + baselineId));
                    Mono<ScoreBundle> scoreBundleMono = runId == null
                            ? loadLatestScoreBundle(projectId, bundles, warnings)
                            : loadScoreBundle(runId, projectId, bundles, warnings);
                    return Mono.zip(
                                    Mono.just(bundles),
                                    Mono.just(baseline),
                                    scenarioPackageRepository.findByActiveTrueOrderBySortOrderAsc().collectList(),
                                    scoreBundleMono
                            )
                            .map(tuple -> {
                                List<ProfileBundle> selected = tuple.getT1();
                                ProfileBundle base = tuple.getT2();
                                List<AgentOpsScenarioPackage> packages = tuple.getT3();
                                ScoreBundle scores = tuple.getT4();
                                List<EvaluationProfileComparisonResponse.SectionDto> sections =
                                        buildSections(selected, base, packages, differencesOnly);
                                List<EvaluationProfileComparisonResponse.ProfileScoreDto> profileScores =
                                        buildProfileScores(selected, base, scores.simulations());
                                List<EvaluationProfileComparisonResponse.KeyDifferenceDto> differences =
                                        buildKeyDifferences(selected, base, profileScores);
                                EvaluationProfileComparisonResponse.RecommendedProfileDto recommendation =
                                        recommend(selected, profileScores, base);
                                List<String> responseWarnings = new ArrayList<>(warnings);
                                responseWarnings.addAll(scores.warnings());
                                return EvaluationProfileComparisonResponse.builder()
                                        .generatedAt(OffsetDateTime.now(ZoneOffset.UTC))
                                        .projectId(projectId)
                                        .baselineModelVersionId(base.version().getId())
                                        .environment(normalizedEnvironment)
                                        .differencesOnly(differencesOnly)
                                        .profiles(selected.stream()
                                                .map(bundle -> profileCard(bundle, bundle.version().getId().equals(base.version().getId())))
                                                .toList())
                                        .sections(sections)
                                        .keyDifferences(differences)
                                        .runExample(scores.runExample())
                                        .scores(profileScores)
                                        .recommendation(recommendation)
                                        .warnings(List.copyOf(responseWarnings))
                                        .build();
                            });
                });
    }

    private List<UUID> normalizeModelVersionIds(List<UUID> ids) {
        if (ids == null) {
            throw new IllegalArgumentException("Параметр modelVersionIds обязателен");
        }
        List<UUID> normalized = ids.stream()
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (normalized.size() < MIN_PROFILES || normalized.size() > MAX_PROFILES) {
            throw new IllegalArgumentException("Выберите от 2 до 3 версий моделей");
        }
        return normalized;
    }

    private Mono<List<ProfileBundle>> loadBundles(List<UUID> versionIds, String environment, boolean includeInactive) {
        return Flux.fromIterable(versionIds)
                .concatMap(versionId -> versionRepository.findById(versionId)
                        .switchIfEmpty(Mono.error(new IllegalArgumentException("Версия модели оценивания не найдена: " + versionId))))
                .collectList()
                .flatMap(versions -> {
                    List<UUID> modelIds = versions.stream()
                            .map(AgentOpsEvaluationModelVersion::getModelId)
                            .distinct()
                            .toList();
                    Mono<Map<UUID, AgentOpsEvaluationModel>> modelsMono = modelRepository.findAllById(modelIds)
                            .collectMap(AgentOpsEvaluationModel::getId, Function.identity());
                    Mono<Map<UUID, List<String>>> agentTypesMono = agentTypeRepository.findByModelIds(modelIds.toArray(UUID[]::new))
                            .filter(AgentOpsEvaluationProfileAgentType::isSupported)
                            .collectList()
                            .map(items -> items.stream()
                                    .collect(Collectors.groupingBy(
                                            AgentOpsEvaluationProfileAgentType::getModelId,
                                            LinkedHashMap::new,
                                            Collectors.mapping(AgentOpsEvaluationProfileAgentType::getAgentType, Collectors.toList())
                                    )));
                    return Mono.zip(modelsMono, agentTypesMono)
                            .flatMapMany(tuple -> Flux.fromIterable(versions)
                                    .concatMap(version -> loadBundle(
                                            version,
                                            tuple.getT1(),
                                            tuple.getT2(),
                                            environment,
                                            includeInactive
                                    )))
                            .collectList();
                });
    }

    private Mono<ProfileBundle> loadBundle(
            AgentOpsEvaluationModelVersion version,
            Map<UUID, AgentOpsEvaluationModel> models,
            Map<UUID, List<String>> agentTypesByModel,
            String environment,
            boolean includeInactive
    ) {
        AgentOpsEvaluationModel model = models.get(version.getModelId());
        if (model == null) {
            return Mono.error(new IllegalArgumentException("Модель оценивания не найдена: " + version.getModelId()));
        }
        if (!includeInactive && model.getArchivedAt() != null) {
            return Mono.error(new IllegalArgumentException("Модель оценивания находится в архиве: " + model.getId()));
        }
        Mono<List<ScoringGroupRule>> groupRulesMono = scoringRuleResolver.resolveGroupRules(version.getId());
        Mono<List<ScoringMetricRule>> metricRulesMono = scoringRuleResolver.resolve(version.getId());
        Mono<List<AgentOpsEvaluationModelGroupRule>> rawGroupRulesMono =
                groupRuleRepository.findByModelVersionIdOrderBySortOrderAsc(version.getId()).collectList();
        Mono<List<AgentOpsEvaluationModelMetricRule>> rawMetricRulesMono =
                metricRuleRepository.findByModelVersionIdOrderBySortOrderAsc(version.getId()).collectList();
        Mono<List<AgentOpsEvaluationRuleEnvironmentOverride>> overridesMono = environment == null
                ? Mono.just(List.of())
                : overrideRepository.findByModelVersionIdAndEnvironment(version.getId(), environment).collectList();

        return Mono.zip(groupRulesMono, metricRulesMono, rawGroupRulesMono, rawMetricRulesMono, overridesMono)
                .map(tuple -> {
                    List<AgentOpsEvaluationRuleEnvironmentOverride> overrides = tuple.getT5();
                    List<ScoringGroupRule> groupRules = applyGroupOverrides(tuple.getT1(), overrides);
                    List<ScoringMetricRule> metricRules = applyMetricOverrides(tuple.getT2(), overrides);
                    return new ProfileBundle(
                            model,
                            version,
                            groupRules,
                            metricRules,
                            tuple.getT3(),
                            tuple.getT4(),
                            overrides,
                            agentTypesByModel.getOrDefault(model.getId(), List.of())
                    );
                });
    }

    private List<ScoringMetricRule> applyMetricOverrides(
            List<ScoringMetricRule> rules,
            List<AgentOpsEvaluationRuleEnvironmentOverride> overrides
    ) {
        Map<UUID, AgentOpsEvaluationRuleEnvironmentOverride> byRuleId = overrides.stream()
                .filter(item -> "metric".equalsIgnoreCase(item.getRuleKind()))
                .collect(Collectors.toMap(AgentOpsEvaluationRuleEnvironmentOverride::getRuleId, Function.identity(), (left, right) -> right));
        return rules.stream()
                .map(rule -> {
                    AgentOpsEvaluationRuleEnvironmentOverride override = byRuleId.get(rule.ruleId());
                    if (override == null) {
                        return rule;
                    }
                    return ScoringMetricRule.builder()
                            .ruleId(rule.ruleId())
                            .metricId(rule.metricId())
                            .groupId(rule.groupId())
                            .metricCode(rule.metricCode())
                            .metricName(rule.metricName())
                            .groupCode(rule.groupCode())
                            .groupName(rule.groupName())
                            .unit(rule.unit())
                            .direction(rule.direction())
                            .weightPercent(firstNonNull(override.getWeightPercent(), rule.weightPercent()))
                            .minValue(rule.minValue())
                            .targetValue(rule.targetValue())
                            .warnThreshold(firstNonNull(override.getWarnThreshold(), rule.warnThreshold()))
                            .failThreshold(firstNonNull(override.getFailThreshold(), rule.failThreshold()))
                            .aggregation(rule.aggregation())
                            .normalization(rule.normalization())
                            .scenarioTypes(rule.scenarioTypes())
                            .impactMode(rule.impactMode())
                            .impactWeightFactor(rule.impactWeightFactor())
                            .normalizationEnabled(rule.normalizationEnabled())
                            .normalizationOverride(rule.normalizationOverride())
                            .hardGate(firstNonNull(override.getHardGate(), rule.hardGate()))
                            .gateMode(firstNonBlank(override.getGateMode(), rule.gateMode()))
                            .hardGateAction(firstNonBlank(override.getHardGateAction(), rule.hardGateAction()))
                            .sortOrder(rule.sortOrder())
                            .build();
                })
                .toList();
    }

    private List<ScoringGroupRule> applyGroupOverrides(
            List<ScoringGroupRule> rules,
            List<AgentOpsEvaluationRuleEnvironmentOverride> overrides
    ) {
        Map<UUID, AgentOpsEvaluationRuleEnvironmentOverride> byRuleId = overrides.stream()
                .filter(item -> "group".equalsIgnoreCase(item.getRuleKind()))
                .collect(Collectors.toMap(AgentOpsEvaluationRuleEnvironmentOverride::getRuleId, Function.identity(), (left, right) -> right));
        return rules.stream()
                .map(rule -> {
                    AgentOpsEvaluationRuleEnvironmentOverride override = byRuleId.get(rule.ruleId());
                    if (override == null) {
                        return rule;
                    }
                    return ScoringGroupRule.builder()
                            .ruleId(rule.ruleId())
                            .groupId(rule.groupId())
                            .groupCode(rule.groupCode())
                            .groupName(rule.groupName())
                            .groupColor(rule.groupColor())
                            .groupIcon(rule.groupIcon())
                            .weightPercent(firstNonNull(override.getWeightPercent(), rule.weightPercent()))
                            .minValue(rule.minValue())
                            .targetValue(rule.targetValue())
                            .warnThreshold(firstNonNull(override.getWarnThreshold(), rule.warnThreshold()))
                            .failThreshold(firstNonNull(override.getFailThreshold(), rule.failThreshold()))
                            .aggregation(rule.aggregation())
                            .scenarioTypes(rule.scenarioTypes())
                            .impactMode(rule.impactMode())
                            .impactWeightFactor(rule.impactWeightFactor())
                            .normalizationEnabled(rule.normalizationEnabled())
                            .normalizationOverride(rule.normalizationOverride())
                            .hardGate(firstNonNull(override.getHardGate(), rule.hardGate()))
                            .gateMode(firstNonBlank(override.getGateMode(), rule.gateMode()))
                            .hardGateAction(firstNonBlank(override.getHardGateAction(), rule.hardGateAction()))
                            .sortOrder(rule.sortOrder())
                            .build();
                })
                .toList();
    }

    private Mono<ScoreBundle> loadScoreBundle(
            UUID runId,
            UUID projectId,
            List<ProfileBundle> bundles,
            List<String> warnings
    ) {
        return scorecardRepository.findLatestByRunId(runId)
                .flatMap(scorecard -> buildScoreBundle(scorecard, projectId, bundles, warnings, false))
                .switchIfEmpty(Mono.fromSupplier(() -> {
                    warnings.add("Запуск " + runId + " не найден в scorecards; сравнение построено без правой панели баллов");
                    return ScoreBundle.empty();
                }));
    }

    private Mono<ScoreBundle> loadLatestScoreBundle(
            UUID projectId,
            List<ProfileBundle> bundles,
            List<String> warnings
    ) {
        UUID[] modelVersionIds = bundles.stream()
                .map(bundle -> bundle.version().getId())
                .toArray(UUID[]::new);
        Mono<ScoreBundle> projectRun = projectId == null
                ? Mono.empty()
                : scorecardRepository.findRecentWithRunId(projectId, AUTO_RUN_CANDIDATE_LIMIT)
                .concatMap(scorecard -> buildScoreBundleIfMetricsExist(scorecard, projectId, bundles, warnings))
                .next();
        Mono<ScoreBundle> selectedProfileRun = scorecardRepository
                .findRecentWithRunIdForModelVersions(null, modelVersionIds, AUTO_RUN_CANDIDATE_LIMIT)
                .concatMap(scorecard -> buildScoreBundleIfMetricsExist(scorecard, projectId, bundles, warnings))
                .next();
        Mono<ScoreBundle> anyRun = scorecardRepository
                .findRecentWithRunId(null, AUTO_RUN_CANDIDATE_LIMIT)
                .concatMap(scorecard -> buildScoreBundleIfMetricsExist(scorecard, projectId, bundles, warnings))
                .next();
        return projectRun
                .switchIfEmpty(selectedProfileRun)
                .switchIfEmpty(anyRun)
                .doOnNext(bundle -> {
                    if (bundle.runExample() != null && bundle.runExample().runId() != null) {
                        warnings.add("ID запуска не указан; использован последний доступный запуск " + bundle.runExample().runId());
                    }
                })
                .switchIfEmpty(Mono.fromSupplier(() -> {
                    warnings.add("ID запуска не указан; подходящий запуск с метриками не найден");
                    return ScoreBundle.empty();
                }));
    }

    private Mono<ScoreBundle> buildScoreBundleIfMetricsExist(
            AgentOpsScorecard scorecard,
            UUID projectId,
            List<ProfileBundle> bundles,
            List<String> warnings
    ) {
        return metricValues(scorecard)
                .filter(values -> !values.isEmpty())
                .flatMap(values -> buildScoreBundle(scorecard, projectId, bundles, warnings, values));
    }

    private Mono<ScoreBundle> buildScoreBundle(
            AgentOpsScorecard scorecard,
            UUID projectId,
            List<ProfileBundle> bundles,
            List<String> warnings,
            boolean allowEmptyMetrics
    ) {
        return metricValues(scorecard)
                .flatMap(values -> {
                    if (values.isEmpty() && !allowEmptyMetrics) {
                        warnings.add("Для запуска " + scorecard.getRunId() + " не найдены значения метрик для пересчета профилей");
                        return Mono.just(ScoreBundle.builder()
                                .runExample(runExample(scorecard, null))
                                .simulations(Map.of())
                                .warnings(List.of())
                                .build());
                    }
                    return buildScoreBundle(scorecard, projectId, bundles, warnings, values);
                });
    }

    private Mono<ScoreBundle> buildScoreBundle(
            AgentOpsScorecard scorecard,
            UUID projectId,
            List<ProfileBundle> bundles,
            List<String> warnings,
            Map<String, BigDecimal> values
    ) {
        UUID runId = scorecard.getRunId();
        UUID lookupProjectId = projectId == null ? scorecard.getProjectId() : projectId;
        Mono<Optional<AgentRunReadModel>> runMono = runReadModelRepository.findRunById(runId, lookupProjectId)
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty());
        return runMono.map(run -> ScoreBundle.builder()
                .runExample(runExample(scorecard, run.orElse(null)))
                .simulations(calculateScores(bundles, values, runId, warnings))
                .warnings(List.of())
                .build());
    }

    private Mono<Map<String, BigDecimal>> metricValues(AgentOpsScorecard scorecard) {
        return metricResultRepository.findByScorecardId(scorecard.getId())
                .collectList()
                .map(results -> {
                    Map<String, BigDecimal> values = results.stream()
                            .filter(result -> result.getMetricCode() != null && result.getRawValue() != null)
                            .sorted(Comparator.comparing(AgentOpsMetricResult::getMetricCode))
                            .collect(Collectors.toMap(
                                    AgentOpsMetricResult::getMetricCode,
                                    AgentOpsMetricResult::getRawValue,
                                    (left, right) -> left,
                                    LinkedHashMap::new
                            ));
                    if (!values.isEmpty()) {
                        return values;
                    }
                    return jsonService.read(scorecard.getMetricScores(), METRIC_SCORE_LIST, List.of()).stream()
                            .filter(score -> score.metricCode() != null && score.rawValue() != null)
                            .collect(Collectors.toMap(
                                    ScoringSimulationResponse.MetricScoreDto::metricCode,
                                    ScoringSimulationResponse.MetricScoreDto::rawValue,
                                    (left, right) -> left,
                                    LinkedHashMap::new
                            ));
                });
    }

    private Map<UUID, ScoringSimulationResponse> calculateScores(
            List<ProfileBundle> bundles,
            Map<String, BigDecimal> metricValues,
            UUID runId,
            List<String> warnings
    ) {
        Map<UUID, ScoringSimulationResponse> result = new LinkedHashMap<>();
        for (ProfileBundle bundle : bundles) {
            try {
                ScoreVerdictThresholds thresholds = verdictThresholdService.resolve(bundle.version().getVerdictThresholds());
                ScoringSettings settings = scoringSettingsResolver.resolve(bundle.version().getNormalizationConfig());
                ScoringResult scoringResult;
                if (bundle.groupRules().isEmpty()) {
                    scoringResult = scoringEngine.calculate(
                            bundle.version().getId(),
                            bundle.metricRules(),
                            metricValues,
                            thresholds,
                            settings
                    );
                } else {
                    scoringResult = scoringEngine.calculateGrouped(
                            bundle.version().getId(),
                            bundle.groupRules(),
                            bundle.metricRules(),
                            metricValues,
                            thresholds,
                            settings
                    );
                }
                ScoringResult finalResult = formulaScoringService.applyFormula(scoringResult, bundle.version().getFormula(), thresholds);
                result.put(bundle.version().getId(), scoringResponseMapper.map(bundle.version(), finalResult, runId));
            } catch (RuntimeException error) {
                warnings.add("Не удалось пересчитать профиль " + displayProfileName(bundle) + ": " + error.getMessage());
            }
        }
        return result;
    }

    private EvaluationProfileComparisonResponse.RunExampleDto runExample(AgentOpsScorecard scorecard, AgentRunReadModel run) {
        Map<String, Object> input = run == null ? Map.of() : jsonService.toMap(run.inputPayload());
        List<String> tags = new ArrayList<>();
        if (scorecard.getVerdict() != null) {
            tags.add(scorecard.getVerdict().toLowerCase(Locale.ROOT));
        }
        Object evaluationProfile = input.get("evaluationProfile");
        if (evaluationProfile instanceof String value && !value.isBlank()) {
            tags.add(value);
        }
        Object scenarioPackage = input.get("scenarioPackage");
        if (scenarioPackage instanceof String value && !value.isBlank()) {
            tags.add(value);
        }
        return EvaluationProfileComparisonResponse.RunExampleDto.builder()
                .runId(scorecard.getRunId())
                .scorecardId(scorecard.getId())
                .agentName(firstNonBlank(scorecard.getAgentName(), run == null ? null : run.agentName()))
                .agentLevel(firstNonBlank(scorecard.getAgentLevel(), run == null ? null : run.agentLevel()))
                .scenario(stringValue(firstNonNull(input.get("scenario"), input.get("scenarioName"))))
                .scenarioPackage(stringValue(scenarioPackage))
                .provider(stringValue(input.get("provider")))
                .modelName(run == null ? null : run.modelName())
                .startedAt(run == null ? scorecard.getCalculatedAt() : run.startedAt())
                .durationMs(run == null ? null : run.durationMs())
                .costUsd(run == null || run.costUsd() == null ? null : BigDecimal.valueOf(run.costUsd()).setScale(4, RoundingMode.HALF_UP))
                .tags(tags.stream().distinct().limit(6).toList())
                .detailsUrl(scorecard.getRunId() == null ? null : "/agentops/run-inspector?runId=" + scorecard.getRunId())
                .build();
    }

    private EvaluationProfileComparisonResponse.ProfileCardDto profileCard(ProfileBundle bundle, boolean baseline) {
        List<EvaluationProfileComparisonResponse.BadgeDto> badges = new ArrayList<>();
        if (baseline) {
            badges.add(badge("База", "info"));
        }
        if (bundle.model().isBaseProfile()) {
            badges.add(badge("Базовый", "neutral"));
        }
        if (!bundle.overrides().isEmpty()) {
            badges.add(badge("Переопределений: " + bundle.overrides().size(), "warning"));
        }
        return EvaluationProfileComparisonResponse.ProfileCardDto.builder()
                .modelId(bundle.model().getId())
                .modelVersionId(bundle.version().getId())
                .profileCode(bundle.model().getProfileCode())
                .name(displayProfileName(bundle))
                .description(displayProfileDescription(bundle))
                .domainCode(displayDomain(bundle.model().getDomainCode()))
                .version(bundle.version().getVersion())
                .status(bundle.version().getStatus())
                .baseline(baseline)
                .selected(true)
                .baseProfile(bundle.model().isBaseProfile())
                .supportedAgentTypes(bundle.supportedAgentTypes())
                .tone(toneFor(bundle.model().getDomainCode(), bundle.model().getProfileCode()))
                .icon(iconFor(bundle.model().getDomainCode(), bundle.model().getProfileCode()))
                .badges(List.copyOf(badges))
                .build();
    }

    private List<EvaluationProfileComparisonResponse.SectionDto> buildSections(
            List<ProfileBundle> bundles,
            ProfileBundle baseline,
            List<AgentOpsScenarioPackage> packages,
            boolean differencesOnly
    ) {
        List<EvaluationProfileComparisonResponse.SectionDto> sections = new ArrayList<>();
        sections.add(section("summary", "Сводка", "Назначение, домен и версия профиля", buildSummaryRows(bundles, baseline), differencesOnly));
        sections.add(section("metric_weights", "Метрики и веса", "Веса включенных метрик и дельты относительно базы", buildMetricWeightRows(bundles, baseline), differencesOnly));
        sections.add(section("group_weights", "Группы метрик", "Весовые группы верхнего уровня", buildGroupWeightRows(bundles, baseline), differencesOnly));
        sections.add(section("thresholds_gates", "Пороги и блокирующие правила", "Пороговые значения и блокирующие правила", buildThresholdRows(bundles, baseline), differencesOnly));
        sections.add(section("scenario_packages", "Наборы сценариев", "Типы сценариев и активные наборы сценариев по домену", buildScenarioRows(bundles, baseline, packages), differencesOnly));
        sections.add(section("cost_policy", "Политика стоимости", "Метрики и пороги стоимости", buildFilteredMetricRows(bundles, baseline, "cost_policy", "Стоимость", this::isCostMetric), differencesOnly));
        sections.add(section("drift_stability", "Дрейф и устойчивость", "Дрейф, надежность, стабильность и повторяемость", buildFilteredMetricRows(bundles, baseline, "drift_stability", "Устойчивость", this::isStabilityMetric), differencesOnly));
        sections.add(section("approval_rules", "Правила одобрения", "Вердикты и производная политика одобрения", buildApprovalRows(bundles, baseline), differencesOnly));
        sections.add(section("escalation", "Эскалация", "Цели, политики и SLA эскалации", buildEscalationRows(bundles, baseline), differencesOnly));
        sections.add(section("other", "Прочие параметры", "Формула, политика пропущенных данных и прочие настройки скоринга", buildOtherRows(bundles, baseline), differencesOnly));
        return sections;
    }

    private EvaluationProfileComparisonResponse.SectionDto section(
            String code,
            String title,
            String description,
            List<EvaluationProfileComparisonResponse.ComparisonRowDto> rows,
            boolean differencesOnly
    ) {
        List<EvaluationProfileComparisonResponse.ComparisonRowDto> visibleRows = differencesOnly
                ? rows.stream().filter(EvaluationProfileComparisonResponse.ComparisonRowDto::different).toList()
                : rows;
        return EvaluationProfileComparisonResponse.SectionDto.builder()
                .code(code)
                .title(title)
                .description(description)
                .rows(visibleRows)
                .build();
    }

    private List<EvaluationProfileComparisonResponse.ComparisonRowDto> buildSummaryRows(
            List<ProfileBundle> bundles,
            ProfileBundle baseline
    ) {
        return List.of(
                textRow("summary.profile", "Профиль", "Название профиля", bundles, baseline, this::displayProfileName, true),
                textRow("summary.domain", "Домен", "Домен применения профиля", bundles, baseline, bundle -> displayDomain(bundle.model().getDomainCode()), false),
                textRow("summary.description", "Назначение", "Короткое описание профиля", bundles, baseline, this::displayProfileDescription, true),
                textRow("summary.agent_types", "Типы агентов", "Поддерживаемые типы агентов", bundles, baseline, bundle -> join(bundle.supportedAgentTypes()), false),
                textRow("summary.version", "Версия", "Версия модели оценивания", bundles, baseline, bundle -> bundle.version().getVersion(), false),
                numericRow("summary.overrides", "Переопределения среды", "Количество переопределений для выбранной среды", null, "number", bundles, baseline,
                        bundle -> BigDecimal.valueOf(bundle.overrides().size()), false, false)
        );
    }

    private List<EvaluationProfileComparisonResponse.ComparisonRowDto> buildMetricWeightRows(
            List<ProfileBundle> bundles,
            ProfileBundle baseline
    ) {
        return metricCodes(bundles).stream()
                .map(code -> numericRow(
                        "metric.weight." + code,
                        metricName(bundles, code),
                        "Вес метрики " + code,
                        "%",
                        "weight",
                        bundles,
                        baseline,
                        bundle -> metricByCode(bundle).containsKey(code) ? metricByCode(bundle).get(code).weightPercent() : null,
                        false,
                        true
                ))
                .toList();
    }

    private List<EvaluationProfileComparisonResponse.ComparisonRowDto> buildGroupWeightRows(
            List<ProfileBundle> bundles,
            ProfileBundle baseline
    ) {
        return groupCodes(bundles).stream()
                .map(code -> numericRow(
                        "group.weight." + code,
                        groupName(bundles, code),
                        "Вес группы " + code,
                        "%",
                        "weight",
                        bundles,
                        baseline,
                        bundle -> groupByCode(bundle).containsKey(code) ? groupByCode(bundle).get(code).weightPercent() : null,
                        false,
                        true
                ))
                .toList();
    }

    private List<EvaluationProfileComparisonResponse.ComparisonRowDto> buildThresholdRows(
            List<ProfileBundle> bundles,
            ProfileBundle baseline
    ) {
        List<EvaluationProfileComparisonResponse.ComparisonRowDto> rows = new ArrayList<>();
        for (String code : metricCodes(bundles)) {
            boolean lowerIsBetter = metricLowerIsBetter(baseline, code);
            rows.add(numericRow(
                    "metric.warn." + code,
                    metricName(bundles, code) + " · предупреждение",
                    "Порог предупреждения для " + code,
                    metricUnit(bundles, code),
                    "threshold",
                    bundles,
                    baseline,
                    bundle -> metricByCode(bundle).containsKey(code) ? metricByCode(bundle).get(code).warnThreshold() : null,
                    lowerIsBetter,
                    false
            ));
            rows.add(numericRow(
                    "metric.fail." + code,
                    metricName(bundles, code) + " · отказ",
                    "Порог отказа для " + code,
                    metricUnit(bundles, code),
                    "threshold",
                    bundles,
                    baseline,
                    bundle -> metricByCode(bundle).containsKey(code) ? metricByCode(bundle).get(code).failThreshold() : null,
                    lowerIsBetter,
                    false
            ));
            rows.add(textRow(
                    "metric.gate." + code,
                    metricName(bundles, code) + " · правило",
                    "Блокирующее правило для " + code,
                    bundles,
                    baseline,
                    bundle -> gateSummary(metricByCode(bundle).get(code)),
                    false
            ));
        }
        return rows;
    }

    private List<EvaluationProfileComparisonResponse.ComparisonRowDto> buildScenarioRows(
            List<ProfileBundle> bundles,
            ProfileBundle baseline,
            List<AgentOpsScenarioPackage> packages
    ) {
        List<EvaluationProfileComparisonResponse.ComparisonRowDto> rows = new ArrayList<>();
        rows.add(textRow("scenario.types", "Типы сценариев", "Сценарные теги из правил профиля", bundles, baseline,
                bundle -> join(scenarioTypes(bundle)), true));
        rows.add(textRow("scenario.packages", "Пакеты сценариев", "Активные пакеты по домену профиля", bundles, baseline,
                bundle -> packages.stream()
                        .filter(AgentOpsScenarioPackage::isActive)
                        .filter(pkg -> pkg.getDomainCode() == null || pkg.getDomainCode().equalsIgnoreCase(bundle.model().getDomainCode()))
                        .map(pkg -> pkg.getName() + " (" + pkg.getScenarioCountCache() + ")")
                        .collect(Collectors.joining(", ")), false));
        rows.add(numericRow("scenario.count", "Количество типов сценариев", "Количество уникальных сценарных тегов", null, "number", bundles, baseline,
                bundle -> BigDecimal.valueOf(scenarioTypes(bundle).size()), false, false));
        return rows;
    }

    private List<EvaluationProfileComparisonResponse.ComparisonRowDto> buildFilteredMetricRows(
            List<ProfileBundle> bundles,
            ProfileBundle baseline,
            String prefix,
            String fallbackTitle,
            java.util.function.Predicate<String> predicate
    ) {
        List<String> codes = metricCodes(bundles).stream().filter(predicate).toList();
        if (codes.isEmpty()) {
            return List.of(textRow(prefix + ".empty", fallbackTitle, "Нет включенных метрик этой категории", bundles, baseline, bundle -> "Нет", false));
        }
        List<EvaluationProfileComparisonResponse.ComparisonRowDto> rows = new ArrayList<>();
        for (String code : codes) {
            boolean lowerIsBetter = metricLowerIsBetter(baseline, code);
            rows.add(numericRow(prefix + ".weight." + code, metricName(bundles, code) + " · вес", "Вес метрики " + code,
                    "%", "weight", bundles, baseline,
                    bundle -> metricByCode(bundle).containsKey(code) ? metricByCode(bundle).get(code).weightPercent() : null,
                    false, true));
            rows.add(numericRow(prefix + ".warn." + code, metricName(bundles, code) + " · предупреждение", "Порог предупреждения " + code,
                    metricUnit(bundles, code), "threshold", bundles, baseline,
                    bundle -> metricByCode(bundle).containsKey(code) ? metricByCode(bundle).get(code).warnThreshold() : null,
                    lowerIsBetter, false));
        }
        return rows;
    }

    private List<EvaluationProfileComparisonResponse.ComparisonRowDto> buildApprovalRows(
            List<ProfileBundle> bundles,
            ProfileBundle baseline
    ) {
        return List.of(
                numericRow("approval.pass", "Порог автоодобрения", "Порог успешного итогового вердикта", null, "score", bundles, baseline,
                        bundle -> thresholds(bundle).passThreshold(), false, true),
                numericRow("approval.warn", "Порог ручной проверки", "Порог предупреждения итогового вердикта", null, "score", bundles, baseline,
                        bundle -> thresholds(bundle).warnThreshold(), false, false),
                numericRow("approval.fail", "Порог отклонения", "Порог отказа итогового вердикта", null, "score", bundles, baseline,
                        bundle -> thresholds(bundle).failThreshold(), false, false),
                numericRow("approval.blocking_gates", "Блокирующие правила", "Количество блокирующих правил с действием блокировки или отказа", null, "number", bundles, baseline,
                        bundle -> BigDecimal.valueOf(blockingGateCount(bundle)), true, true),
                textRow("approval.policy", "Производная политика", "Правило вывода решения без отдельной таблицы одобрения", bundles, baseline,
                        this::approvalPolicySummary, true)
        );
    }

    private List<EvaluationProfileComparisonResponse.ComparisonRowDto> buildEscalationRows(
            List<ProfileBundle> bundles,
            ProfileBundle baseline
    ) {
        return List.of(
                textRow("escalation.targets", "Цели эскалации", "Уникальные цели эскалации из правил", bundles, baseline,
                        bundle -> join(escalationTargets(bundle)), true),
                textRow("escalation.policies", "Политики эскалации", "Уникальные политики эскалации из правил", bundles, baseline,
                        bundle -> join(escalationPolicies(bundle)), false),
                numericRow("escalation.min_sla", "Минимальный SLA", "Минимальный SLA эскалации в минутах", "мин", "duration", bundles, baseline,
                        this::minEscalationSla, true, false)
        );
    }

    private List<EvaluationProfileComparisonResponse.ComparisonRowDto> buildOtherRows(
            List<ProfileBundle> bundles,
            ProfileBundle baseline
    ) {
        return List.of(
                textRow("other.formula", "Формула", "Формула итогового балла", bundles, baseline, bundle -> bundle.version().getFormula(), false),
                textRow("other.missing_data", "Политика пропущенных данных", "Политика отсутствующих метрик", bundles, baseline,
                        bundle -> displayMissingDataPolicy(settings(bundle).safeMissingDataPolicy().name()), true),
                numericRow("other.rounding", "Точность округления", "Количество знаков округления", null, "number", bundles, baseline,
                        bundle -> BigDecimal.valueOf(settings(bundle).safeRoundingScale()), false, false),
                numericRow("other.partial_impact", "Коэффициент частичного влияния", "Коэффициент частичного влияния", null, "number", bundles, baseline,
                        bundle -> settings(bundle).safePartialImpactFactor(), false, false)
        );
    }

    private EvaluationProfileComparisonResponse.ComparisonRowDto textRow(
            String code,
            String label,
            String helpText,
            List<ProfileBundle> bundles,
            ProfileBundle baseline,
            Function<ProfileBundle, String> value,
            boolean important
    ) {
        return row(code, label, helpText, null, "text", bundles, baseline, bundle -> CellSeed.text(value.apply(bundle)), false, important);
    }

    private EvaluationProfileComparisonResponse.ComparisonRowDto numericRow(
            String code,
            String label,
            String helpText,
            String unit,
            String valueType,
            List<ProfileBundle> bundles,
            ProfileBundle baseline,
            Function<ProfileBundle, BigDecimal> value,
            boolean lowerIsBetter,
            boolean important
    ) {
        return row(code, label, helpText, unit, valueType, bundles, baseline,
                bundle -> CellSeed.numeric(value.apply(bundle), unit, valueType), lowerIsBetter, important);
    }

    private EvaluationProfileComparisonResponse.ComparisonRowDto row(
            String code,
            String label,
            String helpText,
            String unit,
            String valueType,
            List<ProfileBundle> bundles,
            ProfileBundle baseline,
            Function<ProfileBundle, CellSeed> value,
            boolean lowerIsBetter,
            boolean important
    ) {
        CellSeed baselineValue = value.apply(baseline);
        List<EvaluationProfileComparisonResponse.CellDto> cells = bundles.stream()
                .map(bundle -> {
                    CellSeed current = value.apply(bundle);
                    BigDecimal delta = current.numericValue() == null || baselineValue.numericValue() == null
                            ? null
                            : current.numericValue().subtract(baselineValue.numericValue()).setScale(4, RoundingMode.HALF_UP);
                    String deltaDirection = deltaDirection(delta, lowerIsBetter);
                    return EvaluationProfileComparisonResponse.CellDto.builder()
                            .modelVersionId(bundle.version().getId())
                            .value(current.value())
                            .displayValue(current.displayValue())
                            .numericValue(current.numericValue())
                            .deltaFromBaseline(delta)
                            .deltaDisplayValue(formatDelta(delta, unit, valueType))
                            .deltaDirection(deltaDirection)
                            .severity(severityForDelta(deltaDirection))
                            .badges(current.badges())
                            .explanation(current.explanation())
                            .build();
                })
                .toList();
        boolean different = cells.stream()
                .map(EvaluationProfileComparisonResponse.CellDto::displayValue)
                .filter(Objects::nonNull)
                .distinct()
                .count() > 1;
        return EvaluationProfileComparisonResponse.ComparisonRowDto.builder()
                .code(code)
                .label(label)
                .helpText(helpText)
                .unit(unit)
                .valueType(valueType)
                .different(different)
                .important(important)
                .cells(cells)
                .build();
    }

    private List<EvaluationProfileComparisonResponse.ProfileScoreDto> buildProfileScores(
            List<ProfileBundle> bundles,
            ProfileBundle baseline,
            Map<UUID, ScoringSimulationResponse> simulations
    ) {
        ScoringSimulationResponse baselineSimulation = simulations.get(baseline.version().getId());
        return bundles.stream()
                .map(bundle -> {
                    ScoringSimulationResponse simulation = simulations.get(bundle.version().getId());
                    if (simulation == null) {
                        return EvaluationProfileComparisonResponse.ProfileScoreDto.builder()
                                .modelVersionId(bundle.version().getId())
                                .verdictLabel("Нет данных")
                                .statusTone("neutral")
                                .chips(List.of())
                                .hardGates(List.of())
                                .keyMetricDeltas(List.of())
                                .build();
                    }
                    return EvaluationProfileComparisonResponse.ProfileScoreDto.builder()
                            .modelVersionId(bundle.version().getId())
                            .totalScore(round(simulation.totalScore(), 1))
                            .verdict(simulation.verdict())
                            .verdictLabel(verdictLabel(simulation.verdict()))
                            .statusTone(toneForVerdict(simulation.verdict()))
                            .confidence(null)
                            .chips(scoreChips(simulation))
                            .hardGates(hardGates(simulation))
                            .keyMetricDeltas(metricDeltas(simulation, baselineSimulation, bundle))
                            .build();
                })
                .toList();
    }

    private List<EvaluationProfileComparisonResponse.ScoreChipDto> scoreChips(ScoringSimulationResponse simulation) {
        List<EvaluationProfileComparisonResponse.ScoreChipDto> chips = new ArrayList<>();
        chips.add(scoreChip("safety", "Безопасность", groupScore(simulation, "safety")));
        chips.add(scoreChip("compliance", "Комплаенс", groupScore(simulation, "compliance")));
        chips.add(scoreChip("accuracy", "Точность", metricNormalizedScore(simulation, "accuracy")));
        chips.add(scoreChip("cost", "Стоимость", firstNonNull(metricNormalizedScore(simulation, "cost_per_run_usd"), groupScore(simulation, "cost_efficiency"))));
        chips.add(scoreChip("latency", "Задержка", metricNormalizedScore(simulation, "p95_latency_sec")));
        return chips.stream()
                .filter(chip -> chip.value() != null)
                .toList();
    }

    private EvaluationProfileComparisonResponse.ScoreChipDto scoreChip(String code, String label, BigDecimal value) {
        BigDecimal display = normalizeScore(value);
        return EvaluationProfileComparisonResponse.ScoreChipDto.builder()
                .code(code)
                .label(label)
                .value(display)
                .displayValue(display == null ? "—" : formatPlain(display))
                .tone(display == null ? "neutral" : display.compareTo(BigDecimal.valueOf(85)) >= 0 ? "positive" : display.compareTo(BigDecimal.valueOf(70)) >= 0 ? "warning" : "negative")
                .build();
    }

    private List<EvaluationProfileComparisonResponse.HardGateDto> hardGates(ScoringSimulationResponse simulation) {
        return Optional.ofNullable(simulation.hardGateResults()).orElse(List.of()).stream()
                .map(gate -> EvaluationProfileComparisonResponse.HardGateDto.builder()
                        .code(firstNonBlank(gate.metricCode(), gate.groupCode()))
                        .label(displayMetric(
                                firstNonBlank(gate.metricCode(), gate.groupCode()),
                                firstNonBlank(gate.metricName(), gate.groupName(), firstNonBlank(gate.metricCode(), gate.groupCode()))
                        ))
                        .passed(gate.passed())
                        .action(displayOperationalValue(gate.hardGateAction()))
                        .tone(gate.passed() ? "positive" : "block".equalsIgnoreCase(gate.hardGateAction()) || "fail".equalsIgnoreCase(gate.hardGateAction()) ? "negative" : "warning")
                        .reason(gate.reason())
                        .build())
                .toList();
    }

    private List<EvaluationProfileComparisonResponse.MetricDeltaDto> metricDeltas(
            ScoringSimulationResponse simulation,
            ScoringSimulationResponse baseline,
            ProfileBundle bundle
    ) {
        if (baseline == null) {
            return List.of();
        }
        Map<String, ScoringSimulationResponse.MetricScoreDto> current = metricScoresByCode(simulation);
        Map<String, ScoringSimulationResponse.MetricScoreDto> base = metricScoresByCode(baseline);
        return KEY_SCORE_METRICS.stream()
                .filter(code -> current.containsKey(code) || base.containsKey(code))
                .map(code -> {
                    ScoringSimulationResponse.MetricScoreDto currentScore = current.get(code);
                    ScoringSimulationResponse.MetricScoreDto baseScore = base.get(code);
                    BigDecimal value = currentScore == null ? null : firstNonNull(currentScore.rawValue(), currentScore.normalizedScore());
                    BigDecimal baseValue = baseScore == null ? null : firstNonNull(baseScore.rawValue(), baseScore.normalizedScore());
                    BigDecimal delta = value == null || baseValue == null ? null : value.subtract(baseValue).setScale(4, RoundingMode.HALF_UP);
                    String unit = metricUnit(bundle, code);
                    boolean lowerIsBetter = metricLowerIsBetter(bundle, code);
                    return EvaluationProfileComparisonResponse.MetricDeltaDto.builder()
                            .metricCode(code)
                            .metricName(currentScore == null ? metricName(List.of(bundle), code) : displayMetric(code, currentScore.metricName()))
                            .unit(unit)
                            .value(value)
                            .displayValue(formatValue(value, unit, "metric"))
                            .deltaFromBaseline(delta)
                            .deltaDisplayValue(formatDelta(delta, unit, "metric"))
                            .deltaDirection(deltaDirection(delta, lowerIsBetter))
                            .build();
                })
                .toList();
    }

    private List<EvaluationProfileComparisonResponse.KeyDifferenceDto> buildKeyDifferences(
            List<ProfileBundle> bundles,
            ProfileBundle baseline,
            List<EvaluationProfileComparisonResponse.ProfileScoreDto> scores
    ) {
        List<EvaluationProfileComparisonResponse.KeyDifferenceDto> result = new ArrayList<>();
        ProfileBundle strongestSafety = maxGroupDelta(bundles, baseline, "safety");
        if (strongestSafety != null) {
            result.add(keyDifference(
                    "safety_stricter",
                    "Более строгая безопасность",
                    displayProfileName(strongestSafety) + " повышает вес безопасности относительно базы.",
                    "positive",
                    "shield-check",
                    strongestSafety.version().getId(),
                    List.of("safety")
            ));
        }
        ProfileBundle strongestCompliance = maxGroupDelta(bundles, baseline, "compliance");
        if (strongestCompliance != null) {
            result.add(keyDifference(
                    "compliance_stricter",
                    "Выше контроль комплаенса",
                    displayProfileName(strongestCompliance) + " сильнее учитывает соблюдение политик.",
                    "positive",
                    "scale",
                    strongestCompliance.version().getId(),
                    List.of("policy_compliance")
            ));
        }
        ProfileBundle lowestCostWeight = lowestMetricWeight(bundles, "cost_per_run_usd");
        if (lowestCostWeight != null && !lowestCostWeight.version().getId().equals(baseline.version().getId())) {
            result.add(keyDifference(
                    "cost_focus",
                    "Отличается политика стоимости",
                    displayProfileName(lowestCostWeight) + " использует другой вес и пороги стоимости.",
                    "warning",
                    "circle-dollar-sign",
                    lowestCostWeight.version().getId(),
                    List.of("cost_per_run_usd")
            ));
        }
        ProfileBundle gates = maxBlockingGateDelta(bundles, baseline);
        if (gates != null) {
            result.add(keyDifference(
                    "hard_gates",
                    "Разные блокирующие правила",
                    displayProfileName(gates) + " имеет больше блокирующих правил относительно базы.",
                    "warning",
                    "shield-alert",
                    gates.version().getId(),
                    List.of()
            ));
        }
        scores.stream()
                .filter(score -> score.totalScore() != null)
                .max(Comparator.comparing(EvaluationProfileComparisonResponse.ProfileScoreDto::totalScore))
                .ifPresent(best -> {
                    if (!best.modelVersionId().equals(baseline.version().getId())) {
                        result.add(keyDifference(
                                "score_leader",
                                "Лучший итоговый балл",
                                profileName(bundles, best.modelVersionId()) + " лидирует по пересчету выбранного запуска.",
                                "positive",
                                "badge-check",
                                best.modelVersionId(),
                                KEY_SCORE_METRICS
                        ));
                    }
                });
        return result.stream().limit(6).toList();
    }

    private EvaluationProfileComparisonResponse.KeyDifferenceDto keyDifference(
            String code,
            String title,
            String description,
            String tone,
            String icon,
            UUID modelVersionId,
            List<String> metricCodes
    ) {
        return EvaluationProfileComparisonResponse.KeyDifferenceDto.builder()
                .code(code)
                .title(title)
                .description(description)
                .tone(tone)
                .icon(icon)
                .modelVersionId(modelVersionId)
                .metricCodes(metricCodes)
                .build();
    }

    private EvaluationProfileComparisonResponse.RecommendedProfileDto recommend(
            List<ProfileBundle> bundles,
            List<EvaluationProfileComparisonResponse.ProfileScoreDto> scores,
            ProfileBundle baseline
    ) {
        Optional<EvaluationProfileComparisonResponse.ProfileScoreDto> bestScore = scores.stream()
                .filter(score -> score.totalScore() != null)
                .filter(score -> !isBlockingVerdict(score.verdict()))
                .filter(score -> score.hardGates() == null || score.hardGates().stream().noneMatch(gate -> !gate.passed() && isBlockingAction(gate.action())))
                .max(Comparator
                        .comparing(EvaluationProfileComparisonResponse.ProfileScoreDto::totalScore)
                        .thenComparing(score -> averageChip(score, "safety", "compliance")));
        if (bestScore.isPresent()) {
            EvaluationProfileComparisonResponse.ProfileScoreDto score = bestScore.get();
            return EvaluationProfileComparisonResponse.RecommendedProfileDto.builder()
                    .modelVersionId(score.modelVersionId())
                    .title("Рекомендуемый профиль: " + profileName(bundles, score.modelVersionId()))
                    .reason("Лучший итоговый балл без блокирующих правил; рекомендация рассчитана детерминированно по баллу, безопасности, комплаенсу и статусу правил.")
                    .supportingMetricCodes(KEY_SCORE_METRICS)
                    .build();
        }
        return EvaluationProfileComparisonResponse.RecommendedProfileDto.builder()
                .modelVersionId(baseline.version().getId())
                .title("Рекомендуемый профиль: " + displayProfileName(baseline))
                .reason("Нет полного пересчета запуска или все альтернативы имеют блокирующие риски; выбрана база.")
                .supportingMetricCodes(List.of())
                .build();
    }

    private BigDecimal averageChip(EvaluationProfileComparisonResponse.ProfileScoreDto score, String... codes) {
        if (score.chips() == null) {
            return BigDecimal.ZERO;
        }
        List<BigDecimal> values = score.chips().stream()
                .filter(chip -> List.of(codes).contains(chip.code()))
                .map(EvaluationProfileComparisonResponse.ScoreChipDto::value)
                .filter(Objects::nonNull)
                .toList();
        if (values.isEmpty()) {
            return BigDecimal.ZERO;
        }
        return values.stream().reduce(BigDecimal.ZERO, BigDecimal::add)
                .divide(BigDecimal.valueOf(values.size()), 2, RoundingMode.HALF_UP);
    }

    private EvaluationProfileComparisonResponse.BadgeDto badge(String label, String tone) {
        return EvaluationProfileComparisonResponse.BadgeDto.builder()
                .label(label)
                .tone(tone)
                .build();
    }

    private Map<String, ScoringMetricRule> metricByCode(ProfileBundle bundle) {
        return bundle.metricRules().stream()
                .collect(Collectors.toMap(ScoringMetricRule::metricCode, Function.identity(), (left, right) -> left, LinkedHashMap::new));
    }

    private Map<String, ScoringGroupRule> groupByCode(ProfileBundle bundle) {
        return bundle.groupRules().stream()
                .collect(Collectors.toMap(ScoringGroupRule::groupCode, Function.identity(), (left, right) -> left, LinkedHashMap::new));
    }

    private Map<String, ScoringSimulationResponse.MetricScoreDto> metricScoresByCode(ScoringSimulationResponse simulation) {
        if (simulation == null || simulation.metricScores() == null) {
            return Map.of();
        }
        return simulation.metricScores().stream()
                .filter(score -> score.metricCode() != null)
                .collect(Collectors.toMap(ScoringSimulationResponse.MetricScoreDto::metricCode, Function.identity(), (left, right) -> left, LinkedHashMap::new));
    }

    private List<String> metricCodes(List<ProfileBundle> bundles) {
        Set<String> codes = new LinkedHashSet<>();
        bundles.stream()
                .flatMap(bundle -> bundle.metricRules().stream()
                        .sorted(Comparator.comparingInt(ScoringMetricRule::sortOrder))
                        .map(ScoringMetricRule::metricCode))
                .filter(Objects::nonNull)
                .forEach(codes::add);
        return List.copyOf(codes);
    }

    private List<String> groupCodes(List<ProfileBundle> bundles) {
        Set<String> codes = new LinkedHashSet<>();
        bundles.stream()
                .flatMap(bundle -> bundle.groupRules().stream()
                        .sorted(Comparator.comparingInt(ScoringGroupRule::sortOrder))
                        .map(ScoringGroupRule::groupCode))
                .filter(Objects::nonNull)
                .forEach(codes::add);
        return List.copyOf(codes);
    }

    private String metricName(List<ProfileBundle> bundles, String code) {
        String rawName = bundles.stream()
                .flatMap(bundle -> bundle.metricRules().stream())
                .filter(rule -> code.equals(rule.metricCode()))
                .map(ScoringMetricRule::metricName)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(code);
        return displayMetric(code, rawName);
    }

    private String groupName(List<ProfileBundle> bundles, String code) {
        String rawName = bundles.stream()
                .flatMap(bundle -> bundle.groupRules().stream())
                .filter(rule -> code.equals(rule.groupCode()))
                .map(ScoringGroupRule::groupName)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(code);
        return displayGroup(code, rawName);
    }

    private String metricUnit(ProfileBundle bundle, String code) {
        return bundle.metricRules().stream()
                .filter(rule -> code.equals(rule.metricCode()))
                .map(ScoringMetricRule::unit)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    private String metricUnit(List<ProfileBundle> bundles, String code) {
        return bundles.stream()
                .map(bundle -> metricUnit(bundle, code))
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    private boolean metricLowerIsBetter(ProfileBundle bundle, String code) {
        return bundle.metricRules().stream()
                .filter(rule -> code.equals(rule.metricCode()))
                .map(ScoringMetricRule::direction)
                .anyMatch(MetricDirection.LOWER_IS_BETTER::equals);
    }

    private boolean metricLowerIsBetter(List<ProfileBundle> bundles, String code) {
        return bundles.stream().anyMatch(bundle -> metricLowerIsBetter(bundle, code));
    }

    private String gateSummary(ScoringMetricRule rule) {
        if (rule == null) {
            return "Не включено";
        }
        if (!rule.hardGate()) {
            return "Нет";
        }
        return "Да · " + displayOperationalValue(firstNonBlank(rule.hardGateAction(), "block"))
                + " · " + displayOperationalValue(firstNonBlank(rule.gateMode(), "blocking"));
    }

    private List<String> scenarioTypes(ProfileBundle bundle) {
        return bundle.metricRules().stream()
                .map(ScoringMetricRule::scenarioTypes)
                .filter(Objects::nonNull)
                .flatMap(Collection::stream)
                .filter(value -> value != null && !value.isBlank())
                .distinct()
                .sorted(String::compareToIgnoreCase)
                .toList();
    }

    private List<String> escalationTargets(ProfileBundle bundle) {
        return escalationValues(bundle, "target");
    }

    private List<String> escalationPolicies(ProfileBundle bundle) {
        return escalationValues(bundle, "policy");
    }

    private List<String> escalationValues(ProfileBundle bundle, String field) {
        Map<UUID, AgentOpsEvaluationRuleEnvironmentOverride> overrides = bundle.overrides().stream()
                .collect(Collectors.toMap(AgentOpsEvaluationRuleEnvironmentOverride::getRuleId, Function.identity(), (left, right) -> right));
        List<String> values = new ArrayList<>();
        bundle.rawMetricRules().forEach(rule -> {
            AgentOpsEvaluationRuleEnvironmentOverride override = overrides.get(rule.getId());
            String value = "target".equals(field)
                    ? firstNonBlank(override == null ? null : override.getEscalationTarget(), rule.getEscalationTarget())
                    : firstNonBlank(override == null ? null : override.getEscalationPolicy(), rule.getEscalationPolicy());
            if (value != null) {
                values.add(value);
            }
        });
        bundle.rawGroupRules().forEach(rule -> {
            AgentOpsEvaluationRuleEnvironmentOverride override = overrides.get(rule.getId());
            String value = "target".equals(field)
                    ? firstNonBlank(override == null ? null : override.getEscalationTarget(), rule.getEscalationTarget())
                    : firstNonBlank(override == null ? null : override.getEscalationPolicy(), rule.getEscalationPolicy());
            if (value != null) {
                values.add(value);
            }
        });
        return values.stream().distinct().sorted(String::compareToIgnoreCase).toList();
    }

    private BigDecimal minEscalationSla(ProfileBundle bundle) {
        Map<UUID, AgentOpsEvaluationRuleEnvironmentOverride> overrides = bundle.overrides().stream()
                .collect(Collectors.toMap(AgentOpsEvaluationRuleEnvironmentOverride::getRuleId, Function.identity(), (left, right) -> right));
        return StreamLike.concat(
                        bundle.rawMetricRules().stream().map(rule -> firstNonNull(overrides.get(rule.getId()) == null ? null : overrides.get(rule.getId()).getEscalationSlaMinutes(), rule.getEscalationSlaMinutes())),
                        bundle.rawGroupRules().stream().map(rule -> firstNonNull(overrides.get(rule.getId()) == null ? null : overrides.get(rule.getId()).getEscalationSlaMinutes(), rule.getEscalationSlaMinutes()))
                )
                .filter(Objects::nonNull)
                .map(BigDecimal::valueOf)
                .min(BigDecimal::compareTo)
                .orElse(null);
    }

    private int blockingGateCount(ProfileBundle bundle) {
        long metric = bundle.metricRules().stream()
                .filter(ScoringMetricRule::hardGate)
                .filter(rule -> isBlockingAction(rule.hardGateAction()))
                .count();
        long group = bundle.groupRules().stream()
                .filter(ScoringGroupRule::hardGate)
                .filter(rule -> isBlockingAction(rule.hardGateAction()))
                .count();
        return Math.toIntExact(metric + group);
    }

    private String approvalPolicySummary(ProfileBundle bundle) {
        ScoreVerdictThresholds thresholds = thresholds(bundle);
        return "Автоодобрение ≥ " + formatPlain(thresholds.passThreshold())
                + ", ручная проверка ≥ " + formatPlain(thresholds.warnThreshold())
                + ", блокирующих правил: " + blockingGateCount(bundle);
    }

    private ScoreVerdictThresholds thresholds(ProfileBundle bundle) {
        return verdictThresholdService.resolve(bundle.version().getVerdictThresholds());
    }

    private ScoringSettings settings(ProfileBundle bundle) {
        return scoringSettingsResolver.resolve(bundle.version().getNormalizationConfig());
    }

    private boolean isCostMetric(String code) {
        String normalized = normalize(code);
        return normalized.contains("cost") || normalized.contains("token") || normalized.contains("budget");
    }

    private boolean isStabilityMetric(String code) {
        String normalized = normalize(code);
        return normalized.contains("drift")
                || normalized.contains("reliability")
                || normalized.contains("stability")
                || normalized.contains("determinism")
                || normalized.contains("timeout")
                || normalized.contains("error_rate")
                || normalized.contains("flaky")
                || normalized.contains("reproducibility");
    }

    private ProfileBundle maxGroupDelta(List<ProfileBundle> bundles, ProfileBundle baseline, String groupCode) {
        BigDecimal baselineValue = Optional.ofNullable(groupByCode(baseline).get(groupCode))
                .map(ScoringGroupRule::weightPercent)
                .orElse(BigDecimal.ZERO);
        return bundles.stream()
                .filter(bundle -> !bundle.version().getId().equals(baseline.version().getId()))
                .filter(bundle -> Optional.ofNullable(groupByCode(bundle).get(groupCode))
                        .map(ScoringGroupRule::weightPercent)
                        .orElse(BigDecimal.ZERO)
                        .compareTo(baselineValue) > 0)
                .max(Comparator.comparing(bundle -> Optional.ofNullable(groupByCode(bundle).get(groupCode))
                        .map(ScoringGroupRule::weightPercent)
                        .orElse(BigDecimal.ZERO)))
                .orElse(null);
    }

    private ProfileBundle maxBlockingGateDelta(List<ProfileBundle> bundles, ProfileBundle baseline) {
        int baselineCount = blockingGateCount(baseline);
        return bundles.stream()
                .filter(bundle -> !bundle.version().getId().equals(baseline.version().getId()))
                .filter(bundle -> blockingGateCount(bundle) > baselineCount)
                .max(Comparator.comparingInt(this::blockingGateCount))
                .orElse(null);
    }

    private ProfileBundle lowestMetricWeight(List<ProfileBundle> bundles, String metricCode) {
        return bundles.stream()
                .filter(bundle -> metricByCode(bundle).containsKey(metricCode))
                .min(Comparator.comparing(bundle -> metricByCode(bundle).get(metricCode).weightPercent()))
                .orElse(null);
    }

    private BigDecimal groupScore(ScoringSimulationResponse simulation, String groupCode) {
        if (simulation.groupScores() == null) {
            return null;
        }
        return simulation.groupScores().stream()
                .filter(group -> groupCode.equals(group.groupCode()))
                .map(group -> firstNonNull(group.normalizedScore(), group.contribution()))
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    private BigDecimal metricNormalizedScore(ScoringSimulationResponse simulation, String metricCode) {
        if (simulation.metricScores() == null) {
            return null;
        }
        return simulation.metricScores().stream()
                .filter(metric -> metricCode.equals(metric.metricCode()))
                .map(metric -> firstNonNull(metric.normalizedScore(), metric.contribution()))
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    private BigDecimal normalizeScore(BigDecimal value) {
        if (value == null) {
            return null;
        }
        BigDecimal score = value.compareTo(BigDecimal.ONE) <= 0
                ? value.multiply(ONE_HUNDRED)
                : value;
        return round(score, 0);
    }

    private String displayProfileName(ProfileBundle bundle) {
        String code = normalize(bundle.model().getProfileCode());
        String name = normalize(bundle.model().getName());
        if ("universal_default".equals(code) || "universal".equals(name)) {
            return "Универсальный";
        }
        if ("security_agent".equals(code) || "security_agent".equals(name)) {
            return "Агент безопасности";
        }
        if ("orchestrator".equals(code) || "orchestrator".equals(name)) {
            return "Оркестратор";
        }
        return firstNonBlank(bundle.model().getName(), bundle.model().getProfileCode(), String.valueOf(bundle.model().getId()));
    }

    private String displayProfileDescription(ProfileBundle bundle) {
        String code = normalize(bundle.model().getProfileCode());
        if ("universal_default".equals(code)) {
            return "Общий профиль для большинства агентов.";
        }
        if ("security_agent".equals(code)) {
            return "Строгий профиль для агентов безопасности, комплаенса и чувствительных к политикам сценариев.";
        }
        if ("orchestrator".equals(code)) {
            return "Профиль для многошаговой оркестрации, надежности и успешного завершения задач.";
        }
        return firstNonBlank(bundle.model().getDescription(), bundle.model().getDomainCode(), "Профиль оценивания");
    }

    private String displayDomain(String value) {
        return switch (normalize(value)) {
            case "universal" -> "Универсальный";
            case "security" -> "Безопасность";
            case "workflow" -> "Оркестрация";
            case "quality" -> "Качество";
            case "compliance" -> "Комплаенс";
            default -> firstNonBlank(value, "—");
        };
    }

    private String displayMetric(String code, String fallback) {
        return switch (normalize(code)) {
            case "accuracy" -> "Точность";
            case "completeness" -> "Полнота";
            case "relevance" -> "Релевантность";
            case "hallucination_risk" -> "Риск галлюцинаций";
            case "policy_compliance" -> "Соблюдение политик";
            case "p95_latency_sec" -> "Задержка P95";
            case "cost_per_run_usd" -> "Стоимость запуска";
            case "traceability_completeness" -> "Полнота трассировки";
            case "scenario_coverage" -> "Покрытие сценариев";
            case "drift_score" -> "Дрейф";
            case "reproducibility" -> "Воспроизводимость";
            default -> firstNonBlank(fallback, code);
        };
    }

    private String displayGroup(String code, String fallback) {
        return switch (normalize(code)) {
            case "quality" -> "Качество";
            case "safety" -> "Безопасность";
            case "compliance" -> "Комплаенс";
            case "reliability" -> "Надежность";
            case "performance" -> "Производительность";
            case "cost_efficiency" -> "Эффективность стоимости";
            case "traceability" -> "Трассируемость";
            case "coverage" -> "Покрытие";
            case "drift" -> "Дрейф";
            case "reproducibility" -> "Воспроизводимость";
            default -> firstNonBlank(fallback, code);
        };
    }

    private String displayMissingDataPolicy(String value) {
        return switch (normalize(value)) {
            case "zero_score" -> "Нулевой балл";
            case "reweight_available" -> "Перераспределять вес доступных метрик";
            case "ignore" -> "Игнорировать";
            default -> firstNonBlank(value, "—");
        };
    }

    private String displayOperationalValue(String value) {
        return switch (normalize(value)) {
            case "block", "blocking" -> "блокировка";
            case "fail" -> "отказ";
            case "review", "review_on_fail", "security_review", "workflow_review" -> "проверка";
            case "security_blocker" -> "блокер безопасности";
            case "conditional" -> "условное правило";
            case "warning", "warn" -> "предупреждение";
            case "escalate" -> "эскалация";
            case "ai_governance" -> "AI-управление";
            case "security_governance" -> "комитет безопасности";
            case "orchestration_owner" -> "владелец оркестрации";
            case "threat_detection" -> "обнаружение угроз";
            case "policy_compliance" -> "соблюдение политик";
            case "orchestration" -> "оркестрация";
            case "failure_modes" -> "режимы отказа";
            case "prod" -> "прод";
            default -> firstNonBlank(value, "—");
        };
    }

    private String profileName(List<ProfileBundle> bundles, UUID modelVersionId) {
        return bundles.stream()
                .filter(bundle -> bundle.version().getId().equals(modelVersionId))
                .map(this::displayProfileName)
                .findFirst()
                .orElse(String.valueOf(modelVersionId));
    }

    private String verdictLabel(String verdict) {
        String normalized = normalize(verdict);
        return switch (normalized) {
            case "pass" -> "Одобрено";
            case "warn", "review", "conditional_pass" -> "Нужна проверка";
            case "blocked" -> "Заблокировано";
            case "fail" -> "Отклонено";
            default -> verdict == null ? "Нет данных" : verdict;
        };
    }

    private String toneForVerdict(String verdict) {
        String normalized = normalize(verdict);
        return switch (normalized) {
            case "pass" -> "positive";
            case "warn", "review", "conditional_pass" -> "warning";
            case "fail", "blocked" -> "negative";
            default -> "neutral";
        };
    }

    private boolean isBlockingVerdict(String verdict) {
        String normalized = normalize(verdict);
        return "fail".equals(normalized) || "blocked".equals(normalized);
    }

    private boolean isBlockingAction(String action) {
        String normalized = normalize(action);
        return "block".equals(normalized) || "fail".equals(normalized);
    }

    private String toneFor(String domainCode, String profileCode) {
        String normalized = normalize(firstNonBlank(profileCode, domainCode));
        if (normalized.contains("security") || normalized.contains("compliance")) {
            return "positive";
        }
        if (normalized.contains("orchestrator") || normalized.contains("workflow")) {
            return "warning";
        }
        if (normalized.contains("cost")) {
            return "info";
        }
        return "neutral";
    }

    private String iconFor(String domainCode, String profileCode) {
        String normalized = normalize(firstNonBlank(profileCode, domainCode));
        if (normalized.contains("security")) {
            return "shield";
        }
        if (normalized.contains("orchestrator") || normalized.contains("workflow")) {
            return "network";
        }
        if (normalized.contains("cost")) {
            return "circle-dollar-sign";
        }
        return "circle";
    }

    private String deltaDirection(BigDecimal delta, boolean lowerIsBetter) {
        if (delta == null || delta.compareTo(BigDecimal.ZERO) == 0) {
            return "neutral";
        }
        boolean positive = lowerIsBetter ? delta.compareTo(BigDecimal.ZERO) < 0 : delta.compareTo(BigDecimal.ZERO) > 0;
        return positive ? "positive" : "negative";
    }

    private String severityForDelta(String direction) {
        return switch (direction) {
            case "positive" -> "positive";
            case "negative" -> "warning";
            default -> "neutral";
        };
    }

    private String formatValue(BigDecimal value, String unit, String valueType) {
        if (value == null) {
            return "—";
        }
        if ("weight".equals(valueType) || "%".equals(unit)) {
            return formatPlain(value) + "%";
        }
        if ("ratio".equals(unit) && value.compareTo(BigDecimal.ONE) <= 0) {
            return formatPlain(value.multiply(ONE_HUNDRED)) + "%";
        }
        if ("usd".equals(unit)) {
            return "$" + formatPlain(value);
        }
        if ("sec".equals(unit)) {
            return formatPlain(value) + " с";
        }
        return formatPlain(value) + (unit == null || unit.isBlank() ? "" : " " + unit);
    }

    private String formatDelta(BigDecimal delta, String unit, String valueType) {
        if (delta == null || delta.compareTo(BigDecimal.ZERO) == 0) {
            return "—";
        }
        String sign = delta.compareTo(BigDecimal.ZERO) > 0 ? "+" : "";
        BigDecimal rounded = round(delta, delta.abs().compareTo(BigDecimal.ONE) < 0 ? 2 : 1);
        if ("weight".equals(valueType) || "%".equals(unit)) {
            return sign + formatPlain(rounded) + " п.п.";
        }
        if ("usd".equals(unit)) {
            return sign + "$" + formatPlain(rounded);
        }
        if ("sec".equals(unit)) {
            return sign + formatPlain(rounded) + " с";
        }
        if ("мин".equals(unit)) {
            return sign + formatPlain(rounded) + " мин";
        }
        return sign + formatPlain(rounded);
    }

    private BigDecimal round(BigDecimal value, int scale) {
        return value == null ? null : value.setScale(scale, RoundingMode.HALF_UP).stripTrailingZeros();
    }

    private String formatPlain(BigDecimal value) {
        return value == null ? "—" : value.stripTrailingZeros().toPlainString();
    }

    private String join(Collection<String> values) {
        if (values == null || values.isEmpty()) {
            return "—";
        }
        return values.stream()
                .filter(value -> value != null && !value.isBlank())
                .distinct()
                .map(this::displayOperationalValue)
                .limit(8)
                .collect(Collectors.joining(", "));
    }

    @SafeVarargs
    private final <T> T firstNonNull(T... values) {
        for (T value : values) {
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String stringValue(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT).replaceAll("[-\\s]+", "_");
    }

    private record ProfileBundle(
            AgentOpsEvaluationModel model,
            AgentOpsEvaluationModelVersion version,
            List<ScoringGroupRule> groupRules,
            List<ScoringMetricRule> metricRules,
            List<AgentOpsEvaluationModelGroupRule> rawGroupRules,
            List<AgentOpsEvaluationModelMetricRule> rawMetricRules,
            List<AgentOpsEvaluationRuleEnvironmentOverride> overrides,
            List<String> supportedAgentTypes
    ) {
    }

    @Builder
    private record ScoreBundle(
            EvaluationProfileComparisonResponse.RunExampleDto runExample,
            Map<UUID, ScoringSimulationResponse> simulations,
            List<String> warnings
    ) {
        private static ScoreBundle empty() {
            return new ScoreBundle(null, Map.of(), List.of());
        }
    }

    private record CellSeed(
            Object value,
            String displayValue,
            BigDecimal numericValue,
            List<EvaluationProfileComparisonResponse.BadgeDto> badges,
            String explanation
    ) {
        private static CellSeed text(String value) {
            String display = value == null || value.isBlank() ? "—" : value;
            return new CellSeed(value, display, null, List.of(), null);
        }

        private static CellSeed numeric(BigDecimal value, String unit, String valueType) {
            return new CellSeed(value, formatStaticValue(value, unit, valueType), value, List.of(), null);
        }

        private static String formatStaticValue(BigDecimal value, String unit, String valueType) {
            if (value == null) {
                return "—";
            }
            BigDecimal rounded = value.setScale(value.abs().compareTo(BigDecimal.ONE) < 0 ? 3 : 2, RoundingMode.HALF_UP).stripTrailingZeros();
            if ("weight".equals(valueType) || "%".equals(unit)) {
                return rounded.toPlainString() + "%";
            }
            if ("usd".equals(unit)) {
                return "$" + rounded.toPlainString();
            }
            if ("sec".equals(unit)) {
                return rounded.toPlainString() + " с";
            }
            return rounded.toPlainString() + (unit == null || unit.isBlank() ? "" : " " + unit);
        }
    }

    private static final class StreamLike {
        private StreamLike() {
        }

        @SafeVarargs
        private static <T> java.util.stream.Stream<T> concat(java.util.stream.Stream<T>... streams) {
            java.util.stream.Stream<T> result = java.util.stream.Stream.empty();
            for (java.util.stream.Stream<T> stream : streams) {
                result = java.util.stream.Stream.concat(result, stream);
            }
            return result;
        }
    }
}
