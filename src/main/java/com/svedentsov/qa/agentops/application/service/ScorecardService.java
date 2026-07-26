package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.svedentsov.qa.agentops.api.dto.request.ScorecardCalculationRequest;
import com.svedentsov.qa.agentops.api.dto.response.RunInspectorResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScorecardResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.application.mapper.ScoringSimulationResponseMapper;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsRunReadModelRepository;
import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsMetricResult;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringGroupRule;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringMetricRule;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringResult;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import com.svedentsov.qa.agentops.domain.scoring.service.ScoringEngine;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ScorecardService {

    private static final TypeReference<List<ScoringSimulationResponse.MetricScoreDto>> METRIC_SCORE_LIST =
            new TypeReference<>() {
            };
    private static final TypeReference<List<ScoringSimulationResponse.HardGateResultDto>> HARD_GATE_LIST =
            new TypeReference<>() {
            };
    private static final TypeReference<Map<String, BigDecimal>> GROUP_SCORE_MAP =
            new TypeReference<>() {
            };

    private final AgentOpsEvaluationModelVersionRepository versionRepository;
    private final AgentOpsScorecardRepository scorecardRepository;
    private final ScoringRuleResolver scoringRuleResolver;
    private final ScoringEngine scoringEngine;
    private final ScoringSimulationResponseMapper responseMapper;
    private final AgentOpsJsonService jsonService;
    private final AgentOpsMetricResultRepository metricResultRepository;
    private final MetricValueCollectionService metricValueCollectionService;
    private final ScoreVerdictThresholdService verdictThresholdService;
    private final ScoringSettingsResolver scoringSettingsResolver;
    private final RunLineagePersistenceService runLineagePersistenceService;
    private final SignalQualityCheckService signalQualityCheckService;
    private final AgentOpsRunReadModelRepository runReadModelRepository;
    private final RunSignalValueService runSignalValueService;
    private final RunInspectorRuntimePersistenceService runtimePersistenceService;
    private final FormulaScoringService formulaScoringService;
    private final AgentOpsAlertEvaluationService alertEvaluationService;

    public Mono<ScorecardResponse> calculateAndSave(UUID modelVersionId, ScorecardCalculationRequest request) {
        if (request == null) {
            return Mono.error(new IllegalArgumentException("scorecard calculation request is required"));
        }
        if (request.runId() == null) {
            return calculateAndPersist(modelVersionId, request);
        }
        return scorecardRepository.findByModelVersionIdAndRunId(modelVersionId, request.runId())
                .map(this::mapScorecard)
                .switchIfEmpty(Mono.defer(() -> calculateAndPersist(modelVersionId, request)
                        .onErrorResume(
                                DataIntegrityViolationException.class,
                                error -> scorecardRepository
                                        .findByModelVersionIdAndRunId(modelVersionId, request.runId())
                                        .map(this::mapScorecard)
                                        .switchIfEmpty(Mono.error(error))
                        )));
    }

    private Mono<ScorecardResponse> calculateAndPersist(
            UUID modelVersionId,
            ScorecardCalculationRequest request
    ) {
        Mono<AgentOpsEvaluationModelVersion> versionMono = versionRepository.findById(modelVersionId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Evaluation model version not found: " + modelVersionId)));

        return Mono.zip(versionMono, scoringRuleResolver.resolveGroupRules(modelVersionId), scoringRuleResolver.resolve(modelVersionId))
                .flatMap(tuple -> signalQualityCheckService.checkBeforeMetricCalculation(modelVersionId, request)
                        .flatMap(check -> {
                            if (signalQualityCheckService.isBlocked(check)) {
                                return Mono.error(new IllegalArgumentException(
                                        "Metric calculation blocked by signal quality check " + check.id()
                                ));
                            }
                            return metricValueCollectionService.collect(modelVersionId, tuple.getT3(), request);
                        })
                        .map(collection -> Map.entry(tuple, collection)))
                .flatMap(entry -> {
                    var tuple = entry.getKey();
                    MetricCollectionOutcome collection = entry.getValue();
                    if (collection.metricValues().isEmpty()) {
                        return Mono.error(new IllegalArgumentException("metricValues must contain at least one metric or be collectable"));
                    }
                    ScoringResult result = calculate(modelVersionId, tuple.getT2(), tuple.getT3(), collection.metricValues(), tuple.getT1());
                    ScoringSimulationResponse simulation = responseMapper.map(tuple.getT1(), result);
                    Map<String, BigDecimal> groupScores = buildGroupScores(simulation);
                    AgentOpsScorecard scorecard = AgentOpsScorecard.builder()
                            .modelVersionId(modelVersionId)
                            .projectId(request.projectId())
                            .agentName(request.agentName())
                            .agentLevel(request.agentLevel())
                            .runId(request.runId())
                            .periodStart(toOffset(request.periodStart()))
                            .periodEnd(toOffset(request.periodEnd()))
                            .totalScore(result.totalScore())
                            .verdict(result.verdict().code())
                            .groupScores(jsonService.toJson(groupScores))
                            .metricScores(jsonService.toJson(simulation.metricScores()))
                            .hardGateResults(jsonService.toJson(simulation.hardGateResults()))
                            .recommendationRefs(Json.of("[]"))
                            .calculatedAt(OffsetDateTime.now(ZoneOffset.UTC))
                            .build();
                    return scorecardRepository.save(scorecard)
                            .flatMap(saved -> persistMetricResults(saved, simulation.metricScores(), collection.provenanceByMetric())
                                    .then(runLineagePersistenceService.persistScorecardLineage(
                                            saved,
                                            simulation.metricScores(),
                                            collection.provenanceByMetric()
                                    ))
                                    .then(persistRuntimeSignals(saved))
                                    .then(recordScorecardCalculatedEvent(saved, simulation))
                                    .then(alertEvaluationService.evaluateAndPersist(mapScorecard(saved)))
                                    .thenReturn(saved))
                            .map(this::mapScorecard);
                });
    }

    private ScoringResult calculate(
            UUID modelVersionId,
            List<ScoringGroupRule> groupRules,
            List<ScoringMetricRule> metricRules,
            Map<String, BigDecimal> metricValues,
            AgentOpsEvaluationModelVersion version
    ) {
        ScoringResult result;
        var thresholds = verdictThresholdService.resolve(version.getVerdictThresholds());
        var settings = scoringSettingsResolver.resolve(version.getNormalizationConfig());
        if (groupRules == null || groupRules.isEmpty()) {
            result = scoringEngine.calculate(
                    modelVersionId,
                    metricRules,
                    metricValues,
                    thresholds,
                    settings
            );
        } else {
            result = scoringEngine.calculateGrouped(
                    modelVersionId,
                    groupRules,
                    metricRules,
                    metricValues,
                    thresholds,
                    settings
            );
        }
        return formulaScoringService.applyFormula(result, version.getFormula(), thresholds);
    }

    public ScorecardResponse mapScorecard(AgentOpsScorecard scorecard) {
        return ScorecardResponse.builder()
                .id(scorecard.getId())
                .modelVersionId(scorecard.getModelVersionId())
                .projectId(scorecard.getProjectId())
                .agentName(scorecard.getAgentName())
                .agentLevel(scorecard.getAgentLevel())
                .runId(scorecard.getRunId())
                .periodStart(scorecard.getPeriodStart())
                .periodEnd(scorecard.getPeriodEnd())
                .totalScore(scorecard.getTotalScore())
                .verdict(scorecard.getVerdict())
                .groupScores(jsonService.read(scorecard.getGroupScores(), GROUP_SCORE_MAP, Map.of()))
                .metricScores(jsonService.read(scorecard.getMetricScores(), METRIC_SCORE_LIST, List.of()))
                .hardGateResults(jsonService.read(scorecard.getHardGateResults(), HARD_GATE_LIST, List.of()))
                .context(Map.of())
                .calculatedAt(scorecard.getCalculatedAt())
                .build();
    }

    private Map<String, BigDecimal> buildGroupScores(ScoringSimulationResponse simulation) {
        if (simulation.groupScores() != null && !simulation.groupScores().isEmpty()) {
            return simulation.groupScores().stream()
                    .collect(Collectors.toMap(
                            score -> score.groupCode() == null ? String.valueOf(score.groupId()) : score.groupCode(),
                            score -> score.contribution() == null ? BigDecimal.ZERO : score.contribution(),
                            (left, right) -> left,
                            LinkedHashMap::new
                    ));
        }
        return buildGroupScores(simulation.metricScores());
    }

    private Map<String, BigDecimal> buildGroupScores(List<ScoringSimulationResponse.MetricScoreDto> metricScores) {
        return metricScores.stream()
                .filter(score -> score.groupCode() != null && !score.groupCode().isBlank())
                .collect(Collectors.groupingBy(
                        score -> score.groupCode().trim(),
                        LinkedHashMap::new,
                        Collectors.mapping(
                                score -> score.contribution() == null ? BigDecimal.ZERO : score.contribution(),
                                Collectors.reducing(BigDecimal.ZERO, BigDecimal::add)
                        )
                ))
                .entrySet()
                .stream()
                .sorted(Map.Entry.comparingByKey())
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        Map.Entry::getValue,
                        (left, right) -> left,
                        LinkedHashMap::new
                ));
    }

    public List<MetricsHubMetricRow> metricRowsFromScorecard(ScorecardResponse scorecard) {
        return scorecard.metricScores().stream()
                .sorted(Comparator.comparing(ScoringSimulationResponse.MetricScoreDto::metricCode))
                .map(score -> new MetricsHubMetricRow(score, true))
                .toList();
    }

    private OffsetDateTime toOffset(Instant instant) {
        return instant == null ? null : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private Mono<Void> persistMetricResults(
            AgentOpsScorecard scorecard,
            List<ScoringSimulationResponse.MetricScoreDto> metricScores,
            Map<String, CollectedMetricValue> provenanceByMetric
    ) {
        if (metricScores == null || metricScores.isEmpty()) {
            return Mono.empty();
        }
        List<AgentOpsMetricResult> results = metricScores.stream()
                .map(score -> {
                    CollectedMetricValue provenance = provenanceByMetric == null ? null : provenanceByMetric.get(score.metricCode());
                    return AgentOpsMetricResult.builder()
                            .scorecardId(scorecard.getId())
                            .modelVersionId(scorecard.getModelVersionId())
                            .projectId(scorecard.getProjectId())
                            .agentName(scorecard.getAgentName())
                            .metricCode(score.metricCode())
                            .metricName(score.metricName())
                            .groupCode(score.groupCode())
                            .groupName(score.groupName())
                            .rawValue(score.rawValue())
                            .normalizedScore(score.normalizedScore())
                            .weightPercent(score.weightPercent())
                            .contribution(score.contribution())
                            .status(score.status())
                            .hardGate(score.hardGate())
                            .collectorType(provenance == null ? null : provenance.collectorType())
                            .sourceConfidence(provenance == null ? null : provenance.sourceConfidence())
                            .missingDataReason(provenance == null ? score.reason() : provenance.missingDataReason())
                            .provenance(jsonService.toJson(provenancePayload(provenance)))
                            .periodStart(scorecard.getPeriodStart())
                            .periodEnd(scorecard.getPeriodEnd())
                            .calculatedAt(scorecard.getCalculatedAt())
                            .build();
                })
                .toList();
        return metricResultRepository.saveAll(results).then();
    }

    private Map<String, Object> provenancePayload(CollectedMetricValue provenance) {
        if (provenance == null || provenance.provenance() == null) {
            return Map.of();
        }
        return provenance.provenance();
    }

    private Mono<Void> persistRuntimeSignals(AgentOpsScorecard scorecard) {
        if (scorecard == null || scorecard.getRunId() == null) {
            return Mono.empty();
        }
        Mono<Optional<AgentRunReadModel>> runMono = runReadModelRepository.findRunById(scorecard.getRunId(), scorecard.getProjectId())
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty());
        return runMono.flatMap(run -> {
            if (run.isEmpty()) {
                return Mono.empty();
            }
            return runSignalValueService.getSignalValues(
                            scorecard.getRunId(),
                            scorecard.getId(),
                            run,
                            List.of(),
                            List.of(),
                            null
                    )
                    .flatMapMany(Flux::fromIterable)
                    .filter(signal -> signal.id() == null)
                    .filter(signal -> signal.value() != null || signal.numericValue() != null)
                    .map(signal -> signalValueCommand(scorecard, signal))
                    .concatMap(runtimePersistenceService::recordSignalValue)
                    .then();
        });
    }

    private RunInspectorRuntimePersistenceService.SignalValueCommand signalValueCommand(
            AgentOpsScorecard scorecard,
            RunInspectorResponse.SignalValueDto signal
    ) {
        Map<String, Object> provenance = new LinkedHashMap<>(signal.provenance() == null ? Map.of() : signal.provenance());
        provenance.putIfAbsent("source", "scorecard_runtime_derivation");
        provenance.putIfAbsent("runId", scorecard.getRunId().toString());
        if (scorecard.getId() != null) {
            provenance.putIfAbsent("scorecardId", scorecard.getId().toString());
        }
        return RunInspectorRuntimePersistenceService.SignalValueCommand.builder()
                .runId(scorecard.getRunId())
                .scorecardId(scorecard.getId())
                .signalCode(signal.code())
                .signalType(signal.signalType())
                .value(signal.value())
                .numericValue(signal.numericValue())
                .unit(signal.unit())
                .source(signal.source())
                .qualityStatus(signal.qualityStatus())
                .usedMetricCodes(signal.usedMetricCodes())
                .formula(signal.formula())
                .provenance(provenance)
                .observedAt(signal.observedAt())
                .build();
    }

    private Mono<Void> recordScorecardCalculatedEvent(
            AgentOpsScorecard scorecard,
            ScoringSimulationResponse simulation
    ) {
        if (scorecard == null || scorecard.getRunId() == null) {
            return Mono.empty();
        }
        OffsetDateTime calculatedAt = scorecard.getCalculatedAt() == null
                ? OffsetDateTime.now(ZoneOffset.UTC)
                : scorecard.getCalculatedAt();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("source", "scorecard_service");
        payload.put("scorecardId", scorecard.getId());
        payload.put("modelVersionId", scorecard.getModelVersionId());
        payload.put("projectId", scorecard.getProjectId());
        payload.put("totalScore", scorecard.getTotalScore());
        payload.put("verdict", scorecard.getVerdict());
        payload.put("metricCount", simulation == null || simulation.metricScores() == null ? 0 : simulation.metricScores().size());
        payload.put("hardGateCount", simulation == null || simulation.hardGateResults() == null ? 0 : simulation.hardGateResults().size());
        return runtimePersistenceService.recordTraceEvent(RunInspectorRuntimePersistenceService.TraceEventCommand.builder()
                        .runId(scorecard.getRunId())
                        .eventType("scorecard_calculated")
                        .name(scorecard.getId() == null ? "scorecard" : scorecard.getId().toString())
                        .status("success")
                        .startedAt(calculatedAt)
                        .completedAt(calculatedAt)
                        .offsetMs(null)
                        .durationMs(0L)
                        .payload(payload)
                        .build())
                .then()
                .onErrorResume(ignored -> Mono.empty());
    }

    public record MetricsHubMetricRow(
            ScoringSimulationResponse.MetricScoreDto score,
            boolean persisted
    ) {
    }
}
