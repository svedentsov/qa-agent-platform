package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.svedentsov.qa.agentops.api.dto.request.ScorecardCalculationRequest;
import com.svedentsov.qa.agentops.api.dto.request.ScoringSimulationRequest;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.application.mapper.ScoringSimulationResponseMapper;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsMetricResult;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoreVerdictThresholds;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringGroupRule;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringMetricRule;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringSettings;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import com.svedentsov.qa.agentops.domain.scoring.service.ScoringEngine;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ScoringSimulationService {

    private static final TypeReference<List<ScoringSimulationResponse.MetricScoreDto>> METRIC_SCORE_LIST =
            new TypeReference<>() {
            };

    private final AgentOpsEvaluationModelVersionRepository versionRepository;
    private final AgentOpsScorecardRepository scorecardRepository;
    private final AgentOpsMetricResultRepository metricResultRepository;
    private final ScoringRuleResolver scoringRuleResolver;
    private final ScoringEngine scoringEngine;
    private final ScoringSimulationResponseMapper responseMapper;
    private final ModelValidationRunService validationRunService;
    private final ScoreVerdictThresholdService verdictThresholdService;
    private final ScoringSettingsResolver scoringSettingsResolver;
    private final MetricValueCollectionService metricValueCollectionService;
    private final AgentOpsJsonService jsonService;

    public Mono<ScoringSimulationResponse> simulate(UUID modelVersionId, ScoringSimulationRequest request) {
        if (request == null) {
            return Mono.error(new IllegalArgumentException("Запрос симуляции обязателен"));
        }
        if ((request.metricValues() == null || request.metricValues().isEmpty()) && request.runId() == null) {
            return Mono.error(new IllegalArgumentException("Передайте значения метрик или идентификатор запуска"));
        }

        Mono<AgentOpsEvaluationModelVersion> versionMono = versionRepository.findById(modelVersionId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Версия модели оценки не найдена: " + modelVersionId)));

        return Mono.zip(versionMono, resolveGroupRules(modelVersionId, request), resolveRules(modelVersionId, request))
                .flatMap(tuple -> resolveMetricValues(modelVersionId, tuple.getT3(), request)
                        .map(values -> responseMapper.map(
                                tuple.getT1(),
                                calculate(modelVersionId, tuple.getT2(), tuple.getT3(), values, tuple.getT1(), request),
                                request.runId()
                        )))
                .flatMap(response -> validationRunService.recordSimulation(modelVersionId, response, request.createdBy())
                        .thenReturn(response));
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
        if (groupRules == null || groupRules.isEmpty()) {
            return scoringEngine.calculate(modelVersionId, metricRules, values, thresholds, settings);
        }
        return scoringEngine.calculateGrouped(modelVersionId, groupRules, metricRules, values, thresholds, settings);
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
                : metricValuesFromRun(request.runId());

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

    private Mono<Map<String, BigDecimal>> metricValuesFromRun(UUID runId) {
        return scorecardRepository.findLatestByRunId(runId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Карточка оценки для запуска не найдена: " + runId)))
                .flatMap(scorecard -> metricResultRepository.findByScorecardId(scorecard.getId())
                        .collectList()
                        .map(results -> valuesFromMetricResults(results, scorecard)));
    }

    private Map<String, BigDecimal> valuesFromMetricResults(List<AgentOpsMetricResult> results, AgentOpsScorecard scorecard) {
        Map<String, BigDecimal> values = new LinkedHashMap<>();
        if (results != null) {
            results.stream()
                    .filter(result -> result.getMetricCode() != null && result.getRawValue() != null)
                    .forEach(result -> values.put(result.getMetricCode(), result.getRawValue()));
        }
        if (!values.isEmpty()) {
            return values;
        }
        jsonService.read(scorecard.getMetricScores(), METRIC_SCORE_LIST, List.of()).stream()
                .filter(score -> score.metricCode() != null && score.rawValue() != null)
                .forEach(score -> values.put(score.metricCode(), score.rawValue()));
        return values;
    }
}
