package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.svedentsov.qa.agentops.api.dto.request.ScorecardCalculationRequest;
import com.svedentsov.qa.agentops.api.dto.request.ScoringSimulationRequest;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.application.mapper.ScoringSimulationResponseMapper;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsMetricResult;
import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsRunReadModelRepository;
import com.svedentsov.qa.agentops.domain.runinspector.entity.AgentOpsRunSignalValue;
import com.svedentsov.qa.agentops.domain.runinspector.repository.AgentOpsRunSignalValueRepository;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoreVerdictThresholds;
import com.svedentsov.qa.agentops.domain.scoring.model.MetricDirection;
import com.svedentsov.qa.agentops.domain.scoring.model.MetricImpactMode;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringGroupRule;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringMetricRule;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringResult;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringSettings;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import com.svedentsov.qa.agentops.domain.scoring.service.ScoringEngine;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ScoringSimulationService {

    private static final TypeReference<List<ScoringSimulationResponse.MetricScoreDto>> METRIC_SCORE_LIST =
            new TypeReference<>() {
            };
    private static final BigDecimal DEFAULT_SENSITIVITY_PERCENT = BigDecimal.TEN;
    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);
    private static final int MAX_SENSITIVITY_ROWS = 30;

    private final AgentOpsEvaluationModelVersionRepository versionRepository;
    private final AgentOpsScorecardRepository scorecardRepository;
    private final AgentOpsMetricResultRepository metricResultRepository;
    private final ScoringRuleResolver scoringRuleResolver;
    private final ScoringEngine scoringEngine;
    private final ScoringSimulationResponseMapper responseMapper;
    private final ScoringDecisionSummaryService decisionSummaryService;
    private final ModelValidationRunService validationRunService;
    private final ScoreVerdictThresholdService verdictThresholdService;
    private final ScoringSettingsResolver scoringSettingsResolver;
    private final MetricValueCollectionService metricValueCollectionService;
    private final AgentOpsRunReadModelRepository runReadModelRepository;
    private final AgentOpsRunSignalValueRepository runSignalValueRepository;
    private final SourceDataCollectionService sourceDataCollectionService;
    private final AgentOpsJsonService jsonService;
    private final FormulaScoringService formulaScoringService;
    private final AgentOpsActorResolver actorResolver;

    public Mono<ScoringSimulationResponse> simulate(UUID modelVersionId, ScoringSimulationRequest request) {
        if (request == null) {
            return Mono.error(new IllegalArgumentException("Запрос симуляции обязателен"));
        }
        if ((request.metricValues() == null || request.metricValues().isEmpty()) && request.runId() == null) {
            return Mono.error(new IllegalArgumentException("Передайте значения метрик или идентификатор запуска"));
        }

        Mono<AgentOpsEvaluationModelVersion> versionMono = versionRepository.findById(modelVersionId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Версия модели оценки не найдена: " + modelVersionId)));

        return actorResolver.resolve(request.createdBy())
                .flatMap(actor -> Mono.zip(versionMono, resolveGroupRules(modelVersionId, request), resolveRules(modelVersionId, request))
                .flatMap(tuple -> resolveMetricValues(modelVersionId, tuple.getT3(), request)
                        .map(values -> {
                            ScoringResult result = calculate(modelVersionId, tuple.getT2(), tuple.getT3(), values, tuple.getT1(), request);
                            ScoringSimulationResponse response = responseMapper.map(tuple.getT1(), result, request.runId());
                            return enrichResponse(modelVersionId, tuple.getT1(), tuple.getT2(), tuple.getT3(), values, request, response);
                        }))
                .flatMap(response -> validationRunService.recordSimulation(modelVersionId, response, actor)
                        .thenReturn(response)));
    }

    private Mono<List<ScoringMetricRule>> resolveRules(UUID modelVersionId, ScoringSimulationRequest request) {
        if (request.rules() != null && !request.rules().isEmpty()) {
            return scoringRuleResolver.resolveOverrides(request.rules());
        }
        return scoringRuleResolver.resolve(modelVersionId);
    }

    private Mono<List<ScoringGroupRule>> resolveGroupRules(UUID modelVersionId, ScoringSimulationRequest request) {
        if (request.groupRules() != null && !request.groupRules().isEmpty()) {
            return scoringRuleResolver.resolveGroupOverrides(request.groupRules());
        }
        return scoringRuleResolver.resolveGroupRules(modelVersionId);
    }

    private com.svedentsov.qa.agentops.domain.scoring.model.ScoringResult calculate(
            UUID modelVersionId,
            List<ScoringGroupRule> groupRules,
            List<ScoringMetricRule> metricRules,
            Map<String, BigDecimal> values,
            AgentOpsEvaluationModelVersion version,
            ScoringSimulationRequest request
    ) {
        ScoreVerdictThresholds thresholds = resolveThresholds(version, request);
        ScoringSettings settings = resolveSettings(version, request);
        ScoringResult result;
        if (groupRules == null || groupRules.isEmpty()) {
            result = scoringEngine.calculate(modelVersionId, metricRules, values, thresholds, settings);
        } else {
            result = scoringEngine.calculateGrouped(modelVersionId, groupRules, metricRules, values, thresholds, settings);
        }
        return formulaScoringService.applyFormula(result, version.getFormula(), thresholds);
    }

    private ScoringSimulationResponse enrichResponse(
            UUID modelVersionId,
            AgentOpsEvaluationModelVersion version,
            List<ScoringGroupRule> groupRules,
            List<ScoringMetricRule> metricRules,
            Map<String, BigDecimal> values,
            ScoringSimulationRequest request,
            ScoringSimulationResponse response
    ) {
        ScoringSimulationResponse.ScoringSimulationResponseBuilder builder = response.toBuilder();
        if (Boolean.TRUE.equals(request.includeDecisionSummary())) {
            builder.decisionSummary(decisionSummaryService.summarize(response));
        }
        if (Boolean.TRUE.equals(request.includeMetricSensitivity())) {
            builder.metricSensitivity(calculateMetricSensitivity(modelVersionId, version, groupRules, metricRules, values, request, response));
        }
        if (Boolean.TRUE.equals(request.includeFormulaExplanation())) {
            builder.formulaExplanation(buildFormulaExplanation(groupRules, metricRules, response, resolveThresholds(version, request)));
        }
        return builder.build();
    }

    private List<ScoringSimulationResponse.MetricSensitivityDto> calculateMetricSensitivity(
            UUID modelVersionId,
            AgentOpsEvaluationModelVersion version,
            List<ScoringGroupRule> groupRules,
            List<ScoringMetricRule> metricRules,
            Map<String, BigDecimal> values,
            ScoringSimulationRequest request,
            ScoringSimulationResponse baseResponse
    ) {
        if (metricRules == null || metricRules.isEmpty() || values == null || values.isEmpty() || baseResponse.totalScore() == null) {
            return List.of();
        }
        BigDecimal ratio = sensitivityRatio(request.metricSensitivityPercent());
        return metricRules.stream()
                .filter(rule -> rule.metricCode() != null && values.get(rule.metricCode()) != null)
                .map(rule -> {
                    BigDecimal baseValue = values.get(rule.metricCode());
                    BigDecimal minusValue = adjustedSensitivityValue(rule, baseValue, ratio, false);
                    BigDecimal plusValue = adjustedSensitivityValue(rule, baseValue, ratio, true);
                    BigDecimal minusDelta = scoreDelta(modelVersionId, version, groupRules, metricRules, values, request, baseResponse.totalScore(), rule.metricCode(), minusValue);
                    BigDecimal plusDelta = scoreDelta(modelVersionId, version, groupRules, metricRules, values, request, baseResponse.totalScore(), rule.metricCode(), plusValue);
                    BigDecimal maxAbsImpact = maxAbs(minusDelta, plusDelta);
                    return ScoringSimulationResponse.MetricSensitivityDto.builder()
                            .metricId(rule.metricId())
                            .metricCode(rule.metricCode())
                            .metricName(rule.metricName())
                            .groupCode(rule.groupCode())
                            .groupName(rule.groupName())
                            .baseValue(baseValue)
                            .minusValue(minusValue)
                            .plusValue(plusValue)
                            .minusScoreDelta(minusDelta)
                            .plusScoreDelta(plusDelta)
                            .maxAbsImpact(maxAbsImpact)
                            .direction(sensitivityDirection(minusDelta, plusDelta))
                            .unit(rule.unit())
                            .build();
                })
                .sorted(Comparator
                        .comparing(
                                ScoringSimulationResponse.MetricSensitivityDto::maxAbsImpact,
                                Comparator.nullsLast(Comparator.reverseOrder())
                        )
                        .thenComparing(ScoringSimulationResponse.MetricSensitivityDto::metricCode, Comparator.nullsLast(String::compareTo)))
                .limit(MAX_SENSITIVITY_ROWS)
                .toList();
    }

    private BigDecimal scoreDelta(
            UUID modelVersionId,
            AgentOpsEvaluationModelVersion version,
            List<ScoringGroupRule> groupRules,
            List<ScoringMetricRule> metricRules,
            Map<String, BigDecimal> values,
            ScoringSimulationRequest request,
            BigDecimal baseScore,
            String metricCode,
            BigDecimal nextValue
    ) {
        try {
            Map<String, BigDecimal> nextValues = new LinkedHashMap<>(values);
            nextValues.put(metricCode, nextValue);
            ScoringResult result = calculate(modelVersionId, groupRules, metricRules, nextValues, version, request);
            return result.totalScore().subtract(baseScore).setScale(4, RoundingMode.HALF_UP);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private BigDecimal sensitivityRatio(BigDecimal requestedPercent) {
        BigDecimal percent = requestedPercent == null || requestedPercent.compareTo(BigDecimal.ZERO) <= 0
                ? DEFAULT_SENSITIVITY_PERCENT
                : requestedPercent.min(BigDecimal.valueOf(100));
        return percent.divide(ONE_HUNDRED, 6, RoundingMode.HALF_UP);
    }

    private BigDecimal adjustedSensitivityValue(ScoringMetricRule rule, BigDecimal baseValue, BigDecimal ratio, boolean plus) {
        if (rule.direction() == MetricDirection.BOOLEAN_PASS) {
            return plus ? BigDecimal.ONE : BigDecimal.ZERO;
        }
        BigDecimal delta = baseValue.abs().multiply(ratio).setScale(6, RoundingMode.HALF_UP);
        if (delta.compareTo(BigDecimal.ZERO) == 0) {
            delta = fallbackSensitivityDelta(rule);
        }
        BigDecimal adjusted = plus ? baseValue.add(delta) : baseValue.subtract(delta);
        if (baseValue.compareTo(BigDecimal.ZERO) >= 0 && adjusted.compareTo(BigDecimal.ZERO) < 0) {
            return BigDecimal.ZERO;
        }
        return adjusted.stripTrailingZeros();
    }

    private BigDecimal fallbackSensitivityDelta(ScoringMetricRule rule) {
        if (rule.direction() == MetricDirection.BOOLEAN_PASS) {
            return BigDecimal.ONE;
        }
        if (rule.targetValue() != null && rule.failThreshold() != null) {
            BigDecimal range = rule.targetValue().subtract(rule.failThreshold()).abs();
            if (range.compareTo(BigDecimal.ZERO) > 0) {
                return range.multiply(BigDecimal.valueOf(0.1)).setScale(6, RoundingMode.HALF_UP);
            }
        }
        return BigDecimal.valueOf(0.1);
    }

    private BigDecimal maxAbs(BigDecimal left, BigDecimal right) {
        BigDecimal leftAbs = left == null ? BigDecimal.ZERO : left.abs();
        BigDecimal rightAbs = right == null ? BigDecimal.ZERO : right.abs();
        return leftAbs.max(rightAbs).setScale(4, RoundingMode.HALF_UP);
    }

    private String sensitivityDirection(BigDecimal minusDelta, BigDecimal plusDelta) {
        BigDecimal minusAbs = minusDelta == null ? BigDecimal.ZERO : minusDelta.abs();
        BigDecimal plusAbs = plusDelta == null ? BigDecimal.ZERO : plusDelta.abs();
        if (minusAbs.compareTo(BigDecimal.ZERO) == 0 && plusAbs.compareTo(BigDecimal.ZERO) == 0) {
            return "neutral";
        }
        if (plusAbs.compareTo(minusAbs) >= 0) {
            return plusDelta != null && plusDelta.compareTo(BigDecimal.ZERO) >= 0 ? "higher_improves" : "higher_degrades";
        }
        return minusDelta != null && minusDelta.compareTo(BigDecimal.ZERO) >= 0 ? "lower_improves" : "lower_degrades";
    }

    private ScoringSimulationResponse.FormulaExplanationDto buildFormulaExplanation(
            List<ScoringGroupRule> groupRules,
            List<ScoringMetricRule> metricRules,
            ScoringSimulationResponse response,
            ScoreVerdictThresholds thresholds
    ) {
        boolean grouped = groupRules != null && !groupRules.isEmpty();
        return ScoringSimulationResponse.FormulaExplanationDto.builder()
                .finalFormula(grouped
                        ? "Final Score = min(100, Σ(group_normalized_score × group_effective_weight × group_impact_factor))"
                        : "Final Score = min(100, Σ(metric_normalized_score × metric_effective_weight × metric_impact_factor))")
                .groupFormula("Group Score = aggregation(metric_normalized_score × metric_effective_weight) within group")
                .normalizationFormula("Normalized Score is clamped to the 0..1 range and then multiplied by effective weight.")
                .verdictFormula(verdictFormula(thresholds))
                .scoreScale(response.scoreScale())
                .normalizationRules(buildNormalizationRules(metricRules, response))
                .weights(buildWeightExplanation(groupRules, metricRules, response))
                .build();
    }

    private String verdictFormula(ScoreVerdictThresholds thresholds) {
        return "PASS ≥ " + thresholds.passThreshold()
                + ", WARN ≥ " + thresholds.warnThreshold()
                + ", FAIL < " + thresholds.warnThreshold()
                + "; failed blocking hard gate overrides score.";
    }

    private List<ScoringSimulationResponse.NormalizationRuleDto> buildNormalizationRules(
            List<ScoringMetricRule> metricRules,
            ScoringSimulationResponse response
    ) {
        Map<String, ScoringSimulationResponse.MetricScoreDto> scoreByCode = safeMetricScores(response).stream()
                .collect(Collectors.toMap(
                        ScoringSimulationResponse.MetricScoreDto::metricCode,
                        Function.identity(),
                        (left, right) -> left,
                        LinkedHashMap::new
                ));
        return metricRules == null ? List.of() : metricRules.stream()
                .map(rule -> {
                    ScoringSimulationResponse.MetricScoreDto score = scoreByCode.get(rule.metricCode());
                    String strategy = normalizationStrategy(rule);
                    return ScoringSimulationResponse.NormalizationRuleDto.builder()
                            .metricId(rule.metricId())
                            .metricCode(rule.metricCode())
                            .metricName(rule.metricName())
                            .groupCode(rule.groupCode())
                            .groupName(rule.groupName())
                            .type(strategy)
                            .direction(rule.direction() == null ? null : rule.direction().code())
                            .formula(normalizationFormula(rule, strategy))
                            .minValue(rule.minValue())
                            .targetValue(rule.targetValue())
                            .warnThreshold(rule.warnThreshold())
                            .failThreshold(rule.failThreshold())
                            .unit(rule.unit())
                            .normalizationApplied(score == null || score.normalizationApplied())
                            .build();
                })
                .toList();
    }

    private List<ScoringSimulationResponse.WeightExplanationDto> buildWeightExplanation(
            List<ScoringGroupRule> groupRules,
            List<ScoringMetricRule> metricRules,
            ScoringSimulationResponse response
    ) {
        Map<String, ScoringSimulationResponse.GroupScoreDto> groupScoreByCode = safeGroupScores(response).stream()
                .filter(score -> score.groupCode() != null)
                .collect(Collectors.toMap(
                        ScoringSimulationResponse.GroupScoreDto::groupCode,
                        Function.identity(),
                        (left, right) -> left,
                        LinkedHashMap::new
                ));
        Map<String, ScoringSimulationResponse.MetricScoreDto> metricScoreByCode = safeMetricScores(response).stream()
                .filter(score -> score.metricCode() != null)
                .collect(Collectors.toMap(
                        ScoringSimulationResponse.MetricScoreDto::metricCode,
                        Function.identity(),
                        (left, right) -> left,
                        LinkedHashMap::new
                ));
        List<ScoringSimulationResponse.WeightExplanationDto> weights = new java.util.ArrayList<>();
        if (groupRules != null) {
            groupRules.forEach(group -> {
                ScoringSimulationResponse.GroupScoreDto score = groupScoreByCode.get(group.groupCode());
                weights.add(ScoringSimulationResponse.WeightExplanationDto.builder()
                        .scope("group")
                        .id(group.groupId())
                        .code(group.groupCode())
                        .name(group.groupName())
                        .weightPercent(group.weightPercent())
                        .effectiveWeightPercent(score == null ? group.weightPercent() : score.effectiveWeightPercent())
                        .impactMode(MetricImpactMode.fromCode(group.impactMode()).name())
                        .impactWeightFactor(group.impactWeightFactor())
                        .aggregation(group.aggregation())
                        .included(true)
                        .build());
            });
        }
        if (metricRules != null) {
            metricRules.forEach(rule -> {
                ScoringSimulationResponse.MetricScoreDto score = metricScoreByCode.get(rule.metricCode());
                weights.add(ScoringSimulationResponse.WeightExplanationDto.builder()
                        .scope("metric")
                        .id(rule.metricId())
                        .code(rule.metricCode())
                        .name(rule.metricName())
                        .groupCode(rule.groupCode())
                        .weightPercent(rule.weightPercent())
                        .effectiveWeightPercent(score == null ? rule.weightPercent() : score.effectiveWeightPercent())
                        .impactMode(MetricImpactMode.fromCode(rule.impactMode()).name())
                        .impactWeightFactor(rule.impactWeightFactor())
                        .aggregation(rule.aggregation())
                        .included(true)
                        .build());
            });
        }
        return List.copyOf(weights);
    }

    private List<ScoringSimulationResponse.MetricScoreDto> safeMetricScores(ScoringSimulationResponse response) {
        return response.metricScores() == null ? List.of() : response.metricScores();
    }

    private List<ScoringSimulationResponse.GroupScoreDto> safeGroupScores(ScoringSimulationResponse response) {
        return response.groupScores() == null ? List.of() : response.groupScores();
    }

    private String normalizationStrategy(ScoringMetricRule rule) {
        if (rule.normalizationOverride() != null && !rule.normalizationOverride().isBlank()) {
            return rule.normalizationOverride();
        }
        if (rule.normalization() != null && !rule.normalization().isBlank()) {
            return rule.normalization();
        }
        if (rule.direction() == MetricDirection.LOWER_IS_BETTER) {
            return "min_max_inverse";
        }
        if (rule.direction() == MetricDirection.TARGET_RANGE) {
            return "target_range";
        }
        if (rule.direction() == MetricDirection.BOOLEAN_PASS) {
            return "boolean_pass";
        }
        return "min_max";
    }

    private String normalizationFormula(ScoringMetricRule rule, String strategy) {
        String normalized = strategy == null ? "" : strategy.trim().toLowerCase().replace('-', '_');
        return switch (normalized) {
            case "min_max_inverse" -> "1 - ((x - target) / (fail - target))";
            case "log" -> "log1p(x - min) / log1p(target - min)";
            case "log_inverse" -> "log1p(fail - x) / log1p(fail - target)";
            case "target_range" -> "1 - distance(x, target_range) / allowed_distance";
            case "boolean_pass" -> "x > 0 ? 1 : 0";
            default -> rule.direction() == MetricDirection.LOWER_IS_BETTER
                    ? "1 - ((x - target) / (fail - target))"
                    : "(x - min_or_fail) / (target - min_or_fail)";
        };
    }

    private ScoreVerdictThresholds resolveThresholds(
            AgentOpsEvaluationModelVersion version,
            ScoringSimulationRequest request
    ) {
        ScoreVerdictThresholds persisted = verdictThresholdService.resolve(version.getVerdictThresholds());
        return new ScoreVerdictThresholds(
                request.verdictPassThreshold() == null ? persisted.passThreshold() : request.verdictPassThreshold(),
                request.verdictWarnThreshold() == null ? persisted.warnThreshold() : request.verdictWarnThreshold(),
                request.verdictFailThreshold() == null ? persisted.failThreshold() : request.verdictFailThreshold()
        );
    }

    private ScoringSettings resolveSettings(
            AgentOpsEvaluationModelVersion version,
            ScoringSimulationRequest request
    ) {
        if (request.normalizationConfig() != null) {
            return scoringSettingsResolver.resolve(jsonService.toJson(request.normalizationConfig()));
        }
        return scoringSettingsResolver.resolve(version.getNormalizationConfig());
    }

    private Mono<Map<String, BigDecimal>> resolveMetricValues(
            UUID modelVersionId,
            List<ScoringMetricRule> rules,
            ScoringSimulationRequest request
    ) {
        Mono<Map<String, BigDecimal>> baseValuesMono = request.runId() == null
                ? Mono.just(new LinkedHashMap<>())
                : metricValuesFromRun(request.runId(), request.projectId());

        return baseValuesMono.flatMap(baseValues -> {
            Map<String, BigDecimal> mergedValues = new LinkedHashMap<>(baseValues);
            if (request.metricValues() != null) {
                mergedValues.putAll(request.metricValues());
            }
            if (!Boolean.TRUE.equals(request.collectMissingValues())) {
                return Mono.just(mergedValues);
            }
            ScorecardCalculationRequest collectionRequest = ScorecardCalculationRequest.builder()
                    .projectId(request.projectId())
                    .agentName(request.agentName())
                    .agentLevel(request.agentLevel())
                    .runId(request.runId())
                    .metricValues(mergedValues)
                    .collectMissingValues(true)
                    .build();
            return metricValueCollectionService.collect(modelVersionId, rules, collectionRequest)
                    .map(MetricCollectionOutcome::metricValues);
        });
    }

    private Mono<Map<String, BigDecimal>> metricValuesFromRun(UUID runId, UUID projectId) {
        Mono<Map<String, BigDecimal>> scorecardValuesMono = scorecardRepository.findLatestByRunId(runId)
                .flatMap(scorecard -> metricResultRepository.findByScorecardId(scorecard.getId())
                        .collectList()
                        .map(results -> valuesFromMetricResults(results, scorecard)))
                .defaultIfEmpty(Map.of());

        return scorecardValuesMono.flatMap(scorecardValues -> metricValuesFromRunData(runId, projectId)
                .map(runValues -> mergeValues(runValues, scorecardValues))
                .switchIfEmpty(scorecardValues.isEmpty()
                        ? Mono.error(new IllegalArgumentException("Запуск или карточка оценки для запуска не найдены: " + runId))
                        : Mono.just(scorecardValues)));
    }

    private Mono<Map<String, BigDecimal>> metricValuesFromRunData(UUID runId, UUID projectId) {
        Mono<Map<String, BigDecimal>> persistedSignalsMono = runSignalValueRepository.findByRunIdOrderByObservedAtAsc(runId)
                .filter(signal -> signal.getSignalCode() != null && signal.getNumericValue() != null)
                .collectMap(signal -> signal.getSignalCode(), AgentOpsRunSignalValue::getNumericValue)
                .map(this::withoutNullValues)
                .defaultIfEmpty(Map.of());
        Mono<Map<String, BigDecimal>> readModelSignalsMono = runReadModelRepository.findRunById(runId, projectId)
                .flatMap(sourceDataCollectionService::collectNumericSignalValues)
                .map(this::withoutNullValues)
                .defaultIfEmpty(Map.of());

        return Mono.zip(readModelSignalsMono, persistedSignalsMono)
                .map(tuple -> mergeValues(tuple.getT1(), tuple.getT2()))
                .filter(values -> !values.isEmpty());
    }

    private Map<String, BigDecimal> valuesFromMetricResults(List<AgentOpsMetricResult> results, AgentOpsScorecard scorecard) {
        Map<String, BigDecimal> values = new LinkedHashMap<>();
        if (results != null) {
            results.stream()
                    .filter(result -> result.getMetricCode() != null && result.getRawValue() != null)
                    .forEach(result -> putValue(values, result.getMetricCode(), result.getRawValue()));
        }
        if (!values.isEmpty()) {
            return values;
        }
        jsonService.read(scorecard.getMetricScores(), METRIC_SCORE_LIST, List.of()).stream()
                .filter(score -> score.metricCode() != null && score.rawValue() != null)
                .forEach(score -> putValue(values, score.metricCode(), score.rawValue()));
        return values;
    }

    private Map<String, BigDecimal> mergeValues(Map<String, BigDecimal> fallback, Map<String, BigDecimal> primary) {
        Map<String, BigDecimal> result = new LinkedHashMap<>();
        withoutNullValues(fallback).forEach((key, value) -> putValue(result, key, value));
        withoutNullValues(primary).forEach((key, value) -> putValue(result, key, value));
        return result;
    }

    private Map<String, BigDecimal> withoutNullValues(Map<String, BigDecimal> values) {
        if (values == null || values.isEmpty()) {
            return Map.of();
        }
        Map<String, BigDecimal> result = new LinkedHashMap<>();
        values.forEach((key, value) -> putValue(result, key, value));
        return result;
    }

    private void putValue(Map<String, BigDecimal> target, String key, BigDecimal value) {
        if (target == null || key == null || key.isBlank() || value == null) {
            return;
        }
        target.put(key, value);
        target.put(camelToSnake(key), value);
    }

    private String camelToSnake(String value) {
        if (value == null || value.isBlank()) {
            return value;
        }
        return value.replaceAll("([a-z])([A-Z])", "$1_$2")
                .replace('-', '_')
                .toLowerCase(java.util.Locale.ROOT);
    }
}
