package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.svedentsov.qa.agentops.api.dto.request.WhatIfSimulationRequest;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.api.dto.response.WhatIfSimulationResponse;
import com.svedentsov.qa.agentops.application.mapper.ScoringSimulationResponseMapper;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsMetricResult;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import com.svedentsov.qa.agentops.domain.runinspector.entity.AgentOpsRunSignalValue;
import com.svedentsov.qa.agentops.domain.runinspector.repository.AgentOpsRunSignalValueRepository;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoreVerdictThresholds;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringGroupRule;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringMetricRule;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringResult;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringSettings;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import com.svedentsov.qa.agentops.domain.scoring.service.ScoringEngine;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class WhatIfSimulationService {

    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);
    private static final BigDecimal DEFAULT_SENSITIVITY_PERCENT = BigDecimal.TEN;
    private static final TypeReference<List<ScoringSimulationResponse.MetricScoreDto>> METRIC_SCORE_LIST =
            new TypeReference<>() {
            };

    private final AgentOpsEvaluationModelVersionRepository versionRepository;
    private final AgentOpsScorecardRepository scorecardRepository;
    private final AgentOpsMetricResultRepository metricResultRepository;
    private final AgentOpsRunSignalValueRepository runSignalValueRepository;
    private final ScoringRuleResolver scoringRuleResolver;
    private final ScoringEngine scoringEngine;
    private final ScoringSimulationResponseMapper responseMapper;
    private final ScoreVerdictThresholdService verdictThresholdService;
    private final ScoringSettingsResolver scoringSettingsResolver;
    private final SignalValueDerivationService derivationService;
    private final AgentOpsJsonService jsonService;

    public Mono<WhatIfSimulationResponse> simulate(UUID modelVersionId, WhatIfSimulationRequest request) {
        if (request == null) {
            return Mono.error(new IllegalArgumentException("what-if simulation request is required"));
        }
        if (isEmpty(request.signalValues()) && isEmpty(request.metricValues()) && request.runId() == null) {
            return Mono.error(new IllegalArgumentException("Provide signalValues, metricValues or runId for what-if simulation"));
        }

        Mono<AgentOpsEvaluationModelVersion> versionMono = versionRepository.findById(modelVersionId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Evaluation model version not found: " + modelVersionId)));

        return Mono.zip(versionMono, resolveGroupRules(modelVersionId, request), resolveRules(modelVersionId, request), baselineData(request))
                .flatMap(tuple -> simulateResolved(
                        modelVersionId,
                        tuple.getT1(),
                        tuple.getT2(),
                        tuple.getT3(),
                        tuple.getT4(),
                        request
                ));
    }

    private Mono<WhatIfSimulationResponse> simulateResolved(
            UUID modelVersionId,
            AgentOpsEvaluationModelVersion version,
            List<ScoringGroupRule> groupRules,
            List<ScoringMetricRule> metricRules,
            BaselineData baseline,
            WhatIfSimulationRequest request
    ) {
        return derivationService.derive(
                        baseline.signalValues(),
                        request.signalValues(),
                        request.metricValues(),
                        metricRules,
                        baseline.metricValues()
                )
                .flatMap(derivation -> {
                    ScoringResult scoringResult = calculate(modelVersionId, groupRules, metricRules, derivation.metricValues(), version, request);
                    ScoringSimulationResponse scoring = responseMapper.map(version, scoringResult, request.runId());
                    WhatIfSimulationResponse partial = response(version, request, baseline, derivation, scoring, null, null);
                    if (Boolean.FALSE.equals(request.includeSensitivity())) {
                        return Mono.just(partial);
                    }
                    return sensitivity(modelVersionId, version, groupRules, metricRules, baseline, request, derivation, scoring.totalScore())
                            .map(items -> response(version, request, baseline, derivation, scoring, items,
                                    recommendations(derivation, scoring, items)));
                });
    }

    private WhatIfSimulationResponse response(
            AgentOpsEvaluationModelVersion version,
            WhatIfSimulationRequest request,
            BaselineData baseline,
            SignalValueDerivationService.DerivationResult derivation,
            ScoringSimulationResponse scoring,
            List<WhatIfSimulationResponse.SensitivityDto> sensitivity,
            List<WhatIfSimulationResponse.RecommendationDto> recommendations
    ) {
        BigDecimal scoreDelta = scoring.totalScore() == null || baseline.totalScore() == null
                ? null
                : scoring.totalScore().subtract(baseline.totalScore()).setScale(4, RoundingMode.HALF_UP);
        List<WhatIfSimulationResponse.RecommendationDto> resolvedRecommendations = recommendations == null
                ? recommendations(derivation, scoring, sensitivity)
                : recommendations;
        return WhatIfSimulationResponse.builder()
                .modelVersionId(scoring.modelVersionId())
                .modelVersion(version.getVersion())
                .sourceRunId(request.runId())
                .savedScenarioId(null)
                .scenarioName(request.scenarioName())
                .totalScore(scoring.totalScore())
                .totalScoreRatio(scoring.totalScoreRatio())
                .baselineTotalScore(baseline.totalScore())
                .scoreDelta(scoreDelta)
                .scoreScale(scoring.scoreScale())
                .verdict(scoring.verdict())
                .baselineVerdict(baseline.verdict())
                .baselineStatus(baseline.status())
                .decisionSummary(decisionSummary(scoring))
                .signals(derivation.signals())
                .derivedSignals(derivation.derivedSignals())
                .metricMappings(derivation.metricMappings())
                .groupScores(scoring.groupScores())
                .metricScores(scoring.metricScores())
                .hardGateResults(scoring.hardGateResults())
                .scoringSummary(scoring.summary())
                .sensitivity(sensitivity == null ? List.of() : sensitivity)
                .recommendations(resolvedRecommendations)
                .build();
    }

    private WhatIfSimulationResponse.DecisionSummaryDto decisionSummary(ScoringSimulationResponse scoring) {
        List<String> failedGates = scoring.hardGateResults() == null
                ? List.of()
                : scoring.hardGateResults().stream()
                .filter(gate -> !gate.passed())
                .map(gate -> gate.metricCode() == null ? gate.groupCode() : gate.metricCode())
                .filter(code -> code != null && !code.isBlank())
                .toList();
        if (!failedGates.isEmpty() || "blocked".equalsIgnoreCase(scoring.verdict())) {
            return WhatIfSimulationResponse.DecisionSummaryDto.builder()
                    .status("blocked")
                    .title("Жесткий порог не пройден")
                    .message("Сценарий заблокирован как минимум одним жестким порогом.")
                    .blockingReason(failedGates.isEmpty() ? "Жесткий порог не выполнен" : "Проваленные пороги: " + String.join(", ", failedGates))
                    .failedGateCodes(failedGates)
                    .build();
        }
        if ("pass".equalsIgnoreCase(scoring.verdict())) {
            return WhatIfSimulationResponse.DecisionSummaryDto.builder()
                    .status("pass")
                    .title("Сценарий пройден")
                    .message("Итоговый балл проходит настроенный порог.")
                    .failedGateCodes(List.of())
                    .build();
        }
        return WhatIfSimulationResponse.DecisionSummaryDto.builder()
                .status(scoring.verdict())
                .title("Сценарий требует внимания")
                .message("Итоговый балл ниже проходного порога или содержит метрики со статусом предупреждения/провала.")
                .failedGateCodes(List.of())
                .build();
    }

    private List<WhatIfSimulationResponse.RecommendationDto> recommendations(
            SignalValueDerivationService.DerivationResult derivation,
            ScoringSimulationResponse scoring,
            List<WhatIfSimulationResponse.SensitivityDto> sensitivity
    ) {
        List<WhatIfSimulationResponse.RecommendationDto> result = new ArrayList<>();
        List<WhatIfSimulationResponse.MetricMappingDto> mappings = derivation == null
                ? List.of()
                : safeList(derivation.metricMappings());
        addHardGateRecommendations(result, scoring, mappings, sensitivity);
        addMissingMetricRecommendations(result, mappings);
        addSensitivityRecommendations(result, sensitivity);
        return result.stream()
                .limit(6)
                .toList();
    }

    private void addHardGateRecommendations(
            List<WhatIfSimulationResponse.RecommendationDto> result,
            ScoringSimulationResponse scoring,
            List<WhatIfSimulationResponse.MetricMappingDto> mappings,
            List<WhatIfSimulationResponse.SensitivityDto> sensitivity
    ) {
        if (scoring == null) {
            return;
        }
        safeList(scoring.hardGateResults()).stream()
                .filter(gate -> !gate.passed())
                .forEach(gate -> {
                    WhatIfSimulationResponse.MetricMappingDto mapping = mappingForGate(gate, mappings);
                    String signalCode = mapping == null ? null : mapping.signalCode();
                    result.add(WhatIfSimulationResponse.RecommendationDto.builder()
                            .priority("critical")
                            .signalCode(signalCode)
                            .metricCode(firstNonBlank(gate.metricCode(), gate.groupCode()))
                            .currentValue(gate.rawValue())
                            .targetValue(gate.failThreshold())
                            .expectedScoreDelta(expectedDelta(sensitivity, signalCode))
                            .message("Устраните провал жесткого порога перед принятием сценария.")
                            .reason(firstNonBlank(gate.reason(), "Порог не выполнен для " + gateLabel(gate)))
                            .build());
                });
    }

    private void addMissingMetricRecommendations(
            List<WhatIfSimulationResponse.RecommendationDto> result,
            List<WhatIfSimulationResponse.MetricMappingDto> mappings
    ) {
        safeList(mappings).stream()
                .filter(mapping -> "missing".equalsIgnoreCase(mapping.status()))
                .filter(mapping -> !hasRecommendationForMetric(result, mapping.metricCode()))
                .forEach(mapping -> result.add(WhatIfSimulationResponse.RecommendationDto.builder()
                        .priority(result.isEmpty() ? "high" : "medium")
                        .metricCode(mapping.metricCode())
                        .message("Передайте значение метрики или настройте источник сигнала для расчета.")
                        .reason(firstNonBlank(mapping.missingReason(), "Для метрики нет доступного значения или связанного сигнала."))
                        .build()));
    }

    private void addSensitivityRecommendations(
            List<WhatIfSimulationResponse.RecommendationDto> result,
            List<WhatIfSimulationResponse.SensitivityDto> sensitivity
    ) {
        safeList(sensitivity).stream()
                .map(this::sensitivityRecommendation)
                .filter(candidate -> candidate != null && candidate.expectedDelta().compareTo(BigDecimal.ZERO) > 0)
                .filter(candidate -> !hasRecommendationForSignal(result, candidate.item().signalCode()))
                .sorted(Comparator
                        .comparing(SensitivityRecommendation::expectedDelta, Comparator.reverseOrder())
                        .thenComparing(candidate -> candidate.item().signalCode(), Comparator.nullsLast(String::compareToIgnoreCase)))
                .forEach(candidate -> result.add(WhatIfSimulationResponse.RecommendationDto.builder()
                        .priority(result.isEmpty() ? "high" : "medium")
                        .signalCode(candidate.item().signalCode())
                        .currentValue(candidate.item().baseValue())
                        .targetValue(candidate.targetValue())
                        .expectedScoreDelta(candidate.expectedDelta())
                        .message(sensitivityMessage(candidate))
                        .reason("Анализ чувствительности показывает измеримое влияние на итоговый балл.")
                        .build()));
    }

    private WhatIfSimulationResponse.MetricMappingDto mappingForGate(
            ScoringSimulationResponse.HardGateResultDto gate,
            List<WhatIfSimulationResponse.MetricMappingDto> mappings
    ) {
        if (gate == null || gate.metricCode() == null) {
            return null;
        }
        return safeList(mappings).stream()
                .filter(mapping -> mapping.metricCode() != null && gate.metricCode().equalsIgnoreCase(mapping.metricCode()))
                .filter(mapping -> mapping.signalCode() != null && !mapping.signalCode().isBlank())
                .findFirst()
                .orElse(null);
    }

    private SensitivityRecommendation sensitivityRecommendation(WhatIfSimulationResponse.SensitivityDto item) {
        if (item == null) {
            return null;
        }
        int comparison = compareNullable(item.minusScoreDelta(), item.plusScoreDelta());
        BigDecimal expectedDelta = comparison >= 0 ? item.minusScoreDelta() : item.plusScoreDelta();
        BigDecimal targetValue = comparison >= 0 ? item.minusValue() : item.plusValue();
        String action = comparison >= 0 ? "decrease" : "increase";
        if (expectedDelta == null || targetValue == null) {
            return null;
        }
        return new SensitivityRecommendation(item, targetValue, expectedDelta, action);
    }

    private int compareNullable(BigDecimal left, BigDecimal right) {
        if (left == null && right == null) {
            return 0;
        }
        if (left == null) {
            return -1;
        }
        if (right == null) {
            return 1;
        }
        return left.compareTo(right);
    }

    private String sensitivityMessage(SensitivityRecommendation recommendation) {
        String displayName = firstNonBlank(recommendation.item().displayName(), recommendation.item().signalCode(), "сигнал");
        String verb = "decrease".equals(recommendation.action()) ? "Снизьте" : "Увеличьте";
        return verb + " значение сигнала «" + displayName + "», чтобы улучшить итоговый балл.";
    }

    private boolean hasRecommendationForSignal(List<WhatIfSimulationResponse.RecommendationDto> recommendations, String signalCode) {
        return signalCode != null && safeList(recommendations).stream()
                .anyMatch(item -> signalCode.equalsIgnoreCase(item.signalCode()));
    }

    private boolean hasRecommendationForMetric(List<WhatIfSimulationResponse.RecommendationDto> recommendations, String metricCode) {
        return metricCode != null && safeList(recommendations).stream()
                .anyMatch(item -> metricCode.equalsIgnoreCase(item.metricCode()));
    }

    private String gateLabel(ScoringSimulationResponse.HardGateResultDto gate) {
        if (gate == null) {
            return "порог";
        }
        return firstNonBlank(gate.metricName(), gate.metricCode(), gate.groupName(), gate.groupCode(), "порог");
    }

    private Mono<List<WhatIfSimulationResponse.SensitivityDto>> sensitivity(
            UUID modelVersionId,
            AgentOpsEvaluationModelVersion version,
            List<ScoringGroupRule> groupRules,
            List<ScoringMetricRule> metricRules,
            BaselineData baseline,
            WhatIfSimulationRequest request,
            SignalValueDerivationService.DerivationResult baseDerivation,
            BigDecimal baseScore
    ) {
        BigDecimal percent = request.sensitivityPercent() == null ? DEFAULT_SENSITIVITY_PERCENT : request.sensitivityPercent();
        BigDecimal ratio = percent.divide(ONE_HUNDRED, 6, RoundingMode.HALF_UP);
        List<WhatIfSimulationResponse.SignalValueDto> editableSignals = baseDerivation.signals().stream()
                .filter(WhatIfSimulationResponse.SignalValueDto::editable)
                .filter(signal -> signal.simulatedValue() != null)
                .limit(20)
                .toList();
        return Flux.fromIterable(editableSignals)
                .concatMap(signal -> sensitivityForSignal(modelVersionId, version, groupRules, metricRules, baseline, request, signal, baseScore, ratio))
                .sort(Comparator
                        .comparing((WhatIfSimulationResponse.SensitivityDto item) -> item.maxAbsImpact() == null ? BigDecimal.ZERO : item.maxAbsImpact(), Comparator.reverseOrder())
                        .thenComparing(WhatIfSimulationResponse.SensitivityDto::signalCode))
                .collectList();
    }

    private Mono<WhatIfSimulationResponse.SensitivityDto> sensitivityForSignal(
            UUID modelVersionId,
            AgentOpsEvaluationModelVersion version,
            List<ScoringGroupRule> groupRules,
            List<ScoringMetricRule> metricRules,
            BaselineData baseline,
            WhatIfSimulationRequest request,
            WhatIfSimulationResponse.SignalValueDto signal,
            BigDecimal baseScore,
            BigDecimal ratio
    ) {
        BigDecimal baseValue = signal.simulatedValue();
        BigDecimal minusValue;
        BigDecimal plusValue;
        if (isBinary(signal.signalCode(), baseValue)) {
            minusValue = BigDecimal.ZERO;
            plusValue = BigDecimal.ONE;
        } else {
            minusValue = baseValue.multiply(BigDecimal.ONE.subtract(ratio)).setScale(6, RoundingMode.HALF_UP);
            plusValue = baseValue.multiply(BigDecimal.ONE.add(ratio)).setScale(6, RoundingMode.HALF_UP);
        }
        return Mono.zip(
                        scoreWithSignal(modelVersionId, version, groupRules, metricRules, baseline, request, signal.signalCode(), minusValue),
                        scoreWithSignal(modelVersionId, version, groupRules, metricRules, baseline, request, signal.signalCode(), plusValue)
                )
                .map(tuple -> {
                    BigDecimal minusDelta = scoreDelta(tuple.getT1(), baseScore);
                    BigDecimal plusDelta = scoreDelta(tuple.getT2(), baseScore);
                    BigDecimal maxAbs = maxAbs(minusDelta, plusDelta);
                    return WhatIfSimulationResponse.SensitivityDto.builder()
                            .signalCode(signal.signalCode())
                            .displayName(signal.displayName())
                            .baseValue(baseValue)
                            .minusValue(minusValue)
                            .plusValue(plusValue)
                            .minusScoreDelta(minusDelta)
                            .plusScoreDelta(plusDelta)
                            .maxAbsImpact(maxAbs)
                            .direction(direction(minusDelta, plusDelta))
                            .unit(signal.unit())
                            .build();
                });
    }

    private Mono<BigDecimal> scoreWithSignal(
            UUID modelVersionId,
            AgentOpsEvaluationModelVersion version,
            List<ScoringGroupRule> groupRules,
            List<ScoringMetricRule> metricRules,
            BaselineData baseline,
            WhatIfSimulationRequest request,
            String signalCode,
            BigDecimal value
    ) {
        Map<String, BigDecimal> overrides = new LinkedHashMap<>();
        if (request.signalValues() != null) {
            overrides.putAll(request.signalValues());
        }
        overrides.put(signalCode, value);
        return derivationService.derive(baseline.signalValues(), overrides, request.metricValues(), metricRules, baseline.metricValues())
                .map(derivation -> calculate(modelVersionId, groupRules, metricRules, derivation.metricValues(), version, request).totalScore());
    }

    private BigDecimal scoreDelta(BigDecimal score, BigDecimal baseScore) {
        return score == null || baseScore == null ? null : score.subtract(baseScore).setScale(4, RoundingMode.HALF_UP);
    }

    private BigDecimal maxAbs(BigDecimal left, BigDecimal right) {
        BigDecimal safeLeft = left == null ? BigDecimal.ZERO : left.abs();
        BigDecimal safeRight = right == null ? BigDecimal.ZERO : right.abs();
        return safeLeft.max(safeRight).setScale(4, RoundingMode.HALF_UP);
    }

    private String direction(BigDecimal minusDelta, BigDecimal plusDelta) {
        BigDecimal minusAbs = minusDelta == null ? BigDecimal.ZERO : minusDelta.abs();
        BigDecimal plusAbs = plusDelta == null ? BigDecimal.ZERO : plusDelta.abs();
        if (plusAbs.compareTo(minusAbs) >= 0) {
            return plusDelta != null && plusDelta.compareTo(BigDecimal.ZERO) >= 0 ? "higher_improves" : "higher_degrades";
        }
        return minusDelta != null && minusDelta.compareTo(BigDecimal.ZERO) >= 0 ? "lower_improves" : "lower_degrades";
    }

    private boolean isBinary(String signalCode, BigDecimal value) {
        if (value == null) {
            return false;
        }
        return signalCode != null
                && signalCode.toLowerCase(Locale.ROOT).endsWith("_flag")
                && (BigDecimal.ZERO.compareTo(value) == 0 || BigDecimal.ONE.compareTo(value) == 0);
    }

    private BigDecimal expectedDelta(List<WhatIfSimulationResponse.SensitivityDto> sensitivity, String signalCode) {
        if (sensitivity == null || signalCode == null) {
            return null;
        }
        return sensitivity.stream()
                .filter(item -> signalCode.equalsIgnoreCase(item.signalCode()))
                .map(WhatIfSimulationResponse.SensitivityDto::maxAbsImpact)
                .findFirst()
                .orElse(null);
    }

    private ScoringResult calculate(
            UUID modelVersionId,
            List<ScoringGroupRule> groupRules,
            List<ScoringMetricRule> metricRules,
            Map<String, BigDecimal> values,
            AgentOpsEvaluationModelVersion version,
            WhatIfSimulationRequest request
    ) {
        ScoreVerdictThresholds thresholds = resolveThresholds(version, request);
        ScoringSettings settings = resolveSettings(version, request);
        if (groupRules == null || groupRules.isEmpty()) {
            return scoringEngine.calculate(modelVersionId, metricRules, values, thresholds, settings);
        }
        return scoringEngine.calculateGrouped(modelVersionId, groupRules, metricRules, values, thresholds, settings);
    }

    private Mono<List<ScoringMetricRule>> resolveRules(UUID modelVersionId, WhatIfSimulationRequest request) {
        if (request.rules() != null && !request.rules().isEmpty()) {
            return scoringRuleResolver.resolveOverrides(request.rules());
        }
        return scoringRuleResolver.resolve(modelVersionId);
    }

    private Mono<List<ScoringGroupRule>> resolveGroupRules(UUID modelVersionId, WhatIfSimulationRequest request) {
        if (request.groupRules() != null && !request.groupRules().isEmpty()) {
            return scoringRuleResolver.resolveGroupOverrides(request.groupRules());
        }
        return scoringRuleResolver.resolveGroupRules(modelVersionId);
    }

    private ScoreVerdictThresholds resolveThresholds(
            AgentOpsEvaluationModelVersion version,
            WhatIfSimulationRequest request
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
            WhatIfSimulationRequest request
    ) {
        if (request.normalizationConfig() != null) {
            return scoringSettingsResolver.resolve(jsonService.toJson(request.normalizationConfig()));
        }
        return scoringSettingsResolver.resolve(version.getNormalizationConfig());
    }

    private Mono<BaselineData> baselineData(WhatIfSimulationRequest request) {
        if (request.runId() == null) {
            return Mono.just(BaselineData.empty("no_data"));
        }
        Mono<AgentOpsScorecard> scorecardMono = scorecardRepository.findLatestByRunId(request.runId());
        Mono<Map<String, BigDecimal>> signalsMono = runSignalValueRepository.findByRunIdOrderByObservedAtAsc(request.runId())
                .filter(signal -> signal.getSignalCode() != null && signal.getNumericValue() != null)
                .collectMap(signal -> normalize(signal.getSignalCode()), AgentOpsRunSignalValue::getNumericValue)
                .map(this::withoutNullValues)
                .defaultIfEmpty(Map.of());
        return scorecardMono
                .flatMap(scorecard -> metricResultRepository.findByScorecardId(scorecard.getId())
                        .collectList()
                        .zipWith(signalsMono)
                        .map(tuple -> new BaselineData(
                                metricValuesFromMetricResults(tuple.getT1(), scorecard),
                                tuple.getT2(),
                                scorecard.getTotalScore(),
                                scorecard.getVerdict(),
                                "available"
                        )))
                .switchIfEmpty(signalsMono.map(signals -> new BaselineData(Map.of(), signals, null, null, signals.isEmpty() ? "no_data" : "signals_only")));
    }

    private Map<String, BigDecimal> metricValuesFromMetricResults(List<AgentOpsMetricResult> results, AgentOpsScorecard scorecard) {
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

    private void putValue(Map<String, BigDecimal> target, String key, BigDecimal value) {
        if (key == null || key.isBlank() || value == null) {
            return;
        }
        target.put(key, value);
        target.putIfAbsent(normalize(key), value);
    }

    private Map<String, BigDecimal> withoutNullValues(Map<String, BigDecimal> values) {
        Map<String, BigDecimal> result = new LinkedHashMap<>();
        if (values != null) {
            values.forEach((key, value) -> putValue(result, key, value));
        }
        return result;
    }

    private boolean isEmpty(Map<String, BigDecimal> values) {
        return values == null || values.isEmpty();
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private <T> List<T> safeList(List<T> values) {
        return values == null ? List.of() : values;
    }

    private record BaselineData(
            Map<String, BigDecimal> metricValues,
            Map<String, BigDecimal> signalValues,
            BigDecimal totalScore,
            String verdict,
            String status
    ) {

        private static BaselineData empty(String status) {
            return new BaselineData(Map.of(), Map.of(), null, null, status);
        }
    }

    private record SensitivityRecommendation(
            WhatIfSimulationResponse.SensitivityDto item,
            BigDecimal targetValue,
            BigDecimal expectedDelta,
            String action
    ) {
    }
}
