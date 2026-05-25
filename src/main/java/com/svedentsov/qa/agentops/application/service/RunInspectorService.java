package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.RunInspectorResponse;
import com.svedentsov.qa.agentops.api.dto.response.SignalMetricMappingResponse;
import com.svedentsov.qa.agentops.api.dto.response.SignalQualityCheckResponse;
import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsEvidenceArtifact;
import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsRunLineageEvent;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsEvidenceArtifactRepository;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsRunLineageEventRepository;
import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsMetricResult;
import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsRunReadModelRepository;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsEvaluationRun;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsEvaluationRunRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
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
public class RunInspectorService {

    private final AgentOpsRunReadModelRepository runReadModelRepository;
    private final AgentOpsEvaluationRunRepository evaluationRunRepository;
    private final AgentOpsScorecardRepository scorecardRepository;
    private final AgentOpsMetricResultRepository metricResultRepository;
    private final AgentOpsRunLineageEventRepository lineageEventRepository;
    private final AgentOpsEvidenceArtifactRepository evidenceArtifactRepository;
    private final SignalMetricMappingService signalMetricMappingService;
    private final RunSignalValueService runSignalValueService;
    private final RunTraceEventService runTraceEventService;
    private final RunAnomalyService runAnomalyService;
    private final MissingSignalService missingSignalService;
    private final RunImpactService runImpactService;
    private final RunInspectorRecommendationService recommendationService;
    private final RunExtractedSignalRowService extractedSignalRowService;
    private final RunSuspiciousValueService suspiciousValueService;
    private final RunTriggeredCheckService triggeredCheckService;
    private final AgentOpsJsonService jsonService;
    private final SignalQualityCheckService signalQualityCheckService;

    public Mono<RunInspectorResponse> getRunInspector(
            UUID runId,
            UUID modelVersionId,
            UUID projectId,
            String selectedSignalCode,
            String selectedMetricCode,
            boolean includeTracePayload
    ) {
        if (runId == null) {
            return Mono.error(new IllegalArgumentException("runId is required"));
        }

        Mono<Optional<AgentRunReadModel>> runMono = runReadModelRepository.findRunById(runId, projectId)
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty());
        Mono<Optional<AgentOpsEvaluationRun>> evaluationRunMono = evaluationRunRepository.findById(runId)
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty());
        Mono<Optional<AgentOpsScorecard>> scorecardMono = scorecardRepository.findLatestByRunId(runId)
                .filter(scorecard -> modelVersionId == null || modelVersionId.equals(scorecard.getModelVersionId()))
                .filter(scorecard -> projectId == null || projectId.equals(scorecard.getProjectId()))
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty());

        return Mono.zip(runMono, evaluationRunMono, scorecardMono)
                .flatMap(tuple -> {
                    Optional<AgentRunReadModel> run = tuple.getT1();
                    Optional<AgentOpsEvaluationRun> evaluationRun = tuple.getT2();
                    Optional<AgentOpsScorecard> scorecard = tuple.getT3();
                    UUID scorecardId = scorecard.map(AgentOpsScorecard::getId).orElse(null);
                    UUID resolvedModelVersionId = modelVersionId != null
                            ? modelVersionId
                            : scorecard.map(AgentOpsScorecard::getModelVersionId).orElse(null);
                    Mono<List<AgentOpsMetricResult>> metricResultsMono = scorecardId == null
                            ? Mono.just(List.of())
                            : metricResultRepository.findByScorecardId(scorecardId).collectList();
                    Mono<List<AgentOpsRunLineageEvent>> lineageMono = scorecardId == null
                            ? lineageEventRepository.findByRunIdOrderByEventTimeAsc(runId).collectList()
                            : lineageEventRepository.findByScorecardIdOrderByEventTimeAsc(scorecardId).collectList();
                    Mono<List<AgentOpsEvidenceArtifact>> evidenceMono = evidenceArtifactRepository.findByRunIdOrderByCreatedAtAsc(runId)
                            .collectList();
                    Mono<SignalMetricMappingResponse> mappingsMono = signalMetricMappingService.getMappings(
                            null,
                            null,
                            null,
                            null,
                            false,
                            resolvedModelVersionId,
                            runId,
                            projectId,
                            run.map(AgentRunReadModel::agentName)
                                    .or(() -> scorecard.map(AgentOpsScorecard::getAgentName))
                                    .orElse(null),
                            run.map(AgentRunReadModel::agentLevel)
                                    .or(() -> scorecard.map(AgentOpsScorecard::getAgentLevel))
                                    .orElse(null),
                            null,
                            0,
                            10_000,
                            "metric"
                    );

                    return Mono.zip(metricResultsMono, lineageMono, evidenceMono, mappingsMono)
                            .flatMap(data -> buildResponse(
                                    runId,
                                    run,
                                    evaluationRun,
                                    scorecard,
                                    data.getT1(),
                                    data.getT2(),
                                    data.getT3(),
                                    data.getT4(),
                                    selectedSignalCode,
                                    selectedMetricCode,
                                    includeTracePayload
                            ));
                });
    }

    private Mono<RunInspectorResponse> buildResponse(
            UUID runId,
            Optional<AgentRunReadModel> run,
            Optional<AgentOpsEvaluationRun> evaluationRun,
            Optional<AgentOpsScorecard> scorecard,
            List<AgentOpsMetricResult> metricResults,
            List<AgentOpsRunLineageEvent> lineageEvents,
            List<AgentOpsEvidenceArtifact> evidenceArtifacts,
            SignalMetricMappingResponse mappings,
            String selectedSignalCode,
            String selectedMetricCode,
            boolean includeTracePayload
    ) {
        UUID scorecardId = scorecard.map(AgentOpsScorecard::getId).orElse(null);
        Mono<List<RunInspectorResponse.SignalValueDto>> signalsMono = runSignalValueService.getSignalValues(
                runId,
                scorecardId,
                run,
                metricResults,
                lineageEvents,
                mappings
        );
        Mono<List<RunInspectorResponse.TraceEventDto>> traceMono = runTraceEventService.getTraceEvents(
                runId,
                run,
                lineageEvents,
                includeTracePayload
        );
        Mono<Optional<SignalQualityCheckResponse>> signalQualityCheckMono = signalQualityCheckService.getLatestCheck(runId)
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty());

        return Mono.zip(signalsMono, traceMono, signalQualityCheckMono)
                .flatMap(tuple -> {
                    List<RunInspectorResponse.SignalValueDto> signals = tuple.getT1();
                    List<RunInspectorResponse.TraceEventDto> traceEvents = tuple.getT2();
                    SignalQualityCheckResponse signalQualityCheck = tuple.getT3().orElse(null);
                    List<RunInspectorResponse.SignalValueDto> rawSignals = partitionSignals(signals, "raw");
                    List<RunInspectorResponse.SignalValueDto> derivedSignals = partitionSignals(signals, "derived");
                    List<RunInspectorResponse.ToolCallDto> toolCalls = runTraceEventService.getToolCalls(traceEvents);
                    List<RunInspectorResponse.MetricImpactDto> metricImpact = mapMetricImpact(metricResults, mappings);
                    List<RunInspectorResponse.EvidenceDto> evidence = mapEvidence(evidenceArtifacts);
                    List<RunInspectorResponse.ExtractedSignalRowDto> extractedSignals =
                            extractedSignalRowService.buildRows(signals, metricImpact, traceEvents);
                    List<RunInspectorResponse.RunAnomalyDto> anomalies = runAnomalyService.detect(signals, metricImpact, toolCalls);
                    List<RunInspectorResponse.SuspiciousValueDto> suspiciousValues =
                            suspiciousValueService.detect(signals, toolCalls);
                    List<RunInspectorResponse.TriggeredCheckDto> triggeredChecks =
                            triggeredCheckService.buildTriggeredChecks(scorecard, signalQualityCheck, metricImpact);

                    return missingSignalService.detectMissingSignals(signals, metricImpact)
                            .map(missingSignals -> {
                                RunInspectorResponse.ScoreImpactDto scoreImpact = runImpactService.buildScoreImpact(
                                        scorecard,
                                        anomalies,
                                        missingSignals
                                );
                                RunInspectorResponse.ConfidenceImpactDto confidenceImpact = runImpactService.buildConfidenceImpact(
                                        signals,
                                        metricResults,
                                        anomalies,
                                        missingSignals
                                );
                                List<RunInspectorResponse.RunRecommendationDto> recommendations =
                                        recommendationService.buildRecommendations(
                                                anomalies,
                                                missingSignals,
                                                suspiciousValues,
                                                triggeredChecks
                                        );
                                String operationalStatus = operationalStatus(run, signalQualityCheck, triggeredChecks);
                                RunInspectorResponse.RunHeaderDto header = buildHeader(
                                        runId,
                                        run,
                                        evaluationRun,
                                        scorecard,
                                        scoreImpact,
                                        confidenceImpact,
                                        operationalStatus
                                );
                                RunInspectorResponse.ScoreSummaryDto scoreSummary = buildScoreSummary(
                                        scorecard,
                                        metricImpact,
                                        scoreImpact,
                                        confidenceImpact,
                                        operationalStatus
                                );
                                return RunInspectorResponse.builder()
                                        .runHeader(header)
                                        .tabs(buildTabs(rawSignals, derivedSignals, traceEvents, toolCalls, evidence, metricImpact))
                                        .rawSignals(rawSignals)
                                        .derivedSignals(derivedSignals)
                                        .traceEvents(traceEvents)
                                        .toolCalls(toolCalls)
                                        .evidence(evidence)
                                        .metricsImpact(metricImpact)
                                        .extractedSignals(extractedSignals)
                                        .scoreSummary(scoreSummary)
                                        .anomalies(anomalies)
                                        .suspiciousValues(suspiciousValues)
                                        .missingSignals(missingSignals)
                                        .triggeredChecks(triggeredChecks)
                                        .scoreImpact(scoreImpact)
                                        .confidenceImpact(confidenceImpact)
                                        .recommendations(recommendations)
                                        .signalQualityCheck(signalQualityCheck)
                                        .selectedContext(buildSelectedContext(
                                                selectedSignalCode,
                                                selectedMetricCode,
                                                signals,
                                                metricImpact,
                                                traceEvents,
                                                evidence
                                        ))
                                        .build();
                            });
                });
    }

    private RunInspectorResponse.RunHeaderDto buildHeader(
            UUID runId,
            Optional<AgentRunReadModel> run,
            Optional<AgentOpsEvaluationRun> evaluationRun,
            Optional<AgentOpsScorecard> scorecard,
            RunInspectorResponse.ScoreImpactDto scoreImpact,
            RunInspectorResponse.ConfidenceImpactDto confidenceImpact,
            String operationalStatus
    ) {
        AgentRunReadModel runModel = run.orElse(null);
        AgentOpsEvaluationRun evaluationRunModel = evaluationRun.orElse(null);
        AgentOpsScorecard scorecardModel = scorecard.orElse(null);
        Map<String, Object> payload = new LinkedHashMap<>();
        if (runModel != null) {
            payload.putAll(safeMap(runModel.inputPayload()));
            payload.putAll(safeMap(runModel.outputResult()));
        }
        return RunInspectorResponse.RunHeaderDto.builder()
                .runId(runId)
                .scorecardId(scorecard.map(AgentOpsScorecard::getId).orElse(null))
                .modelVersionId(scorecard.map(AgentOpsScorecard::getModelVersionId).orElse(null))
                .projectId(scorecard.map(AgentOpsScorecard::getProjectId).orElse(null))
                .status(runModel == null ? null : runModel.status())
                .startedAt(runModel == null ? null : runModel.startedAt())
                .durationMs(runModel == null ? null : runModel.durationMs())
                .agentName(firstNonBlank(
                        scorecardModel == null ? null : scorecardModel.getAgentName(),
                        runModel == null ? null : runModel.agentName()
                ))
                .agentLevel(firstNonBlank(
                        scorecardModel == null ? null : scorecardModel.getAgentLevel(),
                        runModel == null ? null : runModel.agentLevel()
                ))
                .scenario(firstText(payload, "scenario", "scenarioName", "scenario_name", "scenarioCode", "scenario_code", null))
                .modelName(runModel == null ? null : runModel.modelName())
                .environment(firstNonBlank(
                        evaluationRunModel == null ? null : evaluationRunModel.getEnvironment(),
                        firstText(payload, "environment", "env", "stage", "profile", "runtimeEnvironment", null)
                ))
                .scenarioBuilderDraftId(evaluationRunModel == null ? null : evaluationRunModel.getScenarioBuilderDraftId())
                .scenarioBuilderUrl(scenarioBuilderUrl(evaluationRunModel))
                .costUsd(runModel == null || runModel.costUsd() == null ? null : BigDecimal.valueOf(runModel.costUsd()))
                .totalTokens(runModel == null ? null : runModel.totalTokens())
                .inputTokens(runModel == null ? null : runModel.inputTokens())
                .outputTokens(runModel == null ? null : runModel.outputTokens())
                .totalScore(scorecard.map(AgentOpsScorecard::getTotalScore).orElse(null))
                .adjustedScore(scoreImpact == null ? null : scoreImpact.adjustedScore())
                .confidence(confidenceImpact == null ? null : confidenceImpact.finalConfidence())
                .verdict(scorecard.map(AgentOpsScorecard::getVerdict).orElse(runtimeVerdict(runModel)))
                .operationalStatus(operationalStatus)
                .calculatedAt(scorecard.map(AgentOpsScorecard::getCalculatedAt).orElse(null))
                .build();
    }

    private String scenarioBuilderUrl(AgentOpsEvaluationRun run) {
        if (run == null || run.getScenarioBuilderDraftId() == null) {
            return null;
        }
        return "/ai-agent-testing/scenarios/new?draftId=" + run.getScenarioBuilderDraftId();
    }

    private RunInspectorResponse.ScoreSummaryDto buildScoreSummary(
            Optional<AgentOpsScorecard> scorecard,
            List<RunInspectorResponse.MetricImpactDto> metricImpact,
            RunInspectorResponse.ScoreImpactDto scoreImpact,
            RunInspectorResponse.ConfidenceImpactDto confidenceImpact,
            String operationalStatus
    ) {
        return RunInspectorResponse.ScoreSummaryDto.builder()
                .totalScore(scorecard.map(AgentOpsScorecard::getTotalScore).map(this::scoreRatio).orElse(null))
                .adjustedScore(scoreImpact == null ? null : scoreImpact.adjustedScore())
                .confidence(confidenceImpact == null ? null : confidenceImpact.finalConfidence())
                .verdict(scorecard.map(AgentOpsScorecard::getVerdict).orElse(null))
                .operationalStatus(operationalStatus)
                .groups(buildScoreGroups(scorecard, metricImpact))
                .build();
    }

    private List<RunInspectorResponse.ScoreGroupDto> buildScoreGroups(
            Optional<AgentOpsScorecard> scorecard,
            List<RunInspectorResponse.MetricImpactDto> metricImpact
    ) {
        Map<String, BigDecimal> persistedGroupScores = scorecard
                .map(AgentOpsScorecard::getGroupScores)
                .map(this::safeBigDecimalMap)
                .orElse(Map.of());
        Map<String, MutableGroupScore> groups = new LinkedHashMap<>();
        for (RunInspectorResponse.MetricImpactDto metric : metricImpact == null ? List.<RunInspectorResponse.MetricImpactDto>of() : metricImpact) {
            String code = firstNonBlank(metric.groupCode(), metric.metricCode());
            if (code == null) {
                continue;
            }
            MutableGroupScore group = groups.computeIfAbsent(normalize(code), ignored -> new MutableGroupScore(code, firstNonBlank(metric.groupName(), code)));
            group.value = group.value.add(metric.contribution() == null ? BigDecimal.ZERO : metric.contribution());
            group.maxValue = group.maxValue.add(metric.weightPercent() == null ? BigDecimal.ZERO : metric.weightPercent());
        }
        for (Map.Entry<String, BigDecimal> entry : persistedGroupScores.entrySet()) {
            MutableGroupScore group = groups.computeIfAbsent(normalize(entry.getKey()), ignored -> new MutableGroupScore(entry.getKey(), entry.getKey()));
            group.value = scoreRatio(entry.getValue());
        }
        return groups.values().stream()
                .map(group -> {
                    BigDecimal normalizedScore = group.maxValue.compareTo(BigDecimal.ZERO) > 0
                            ? group.value.divide(group.maxValue, 6, RoundingMode.HALF_UP)
                            : group.value;
                    return RunInspectorResponse.ScoreGroupDto.builder()
                            .code(group.code)
                            .label(group.label)
                            .value(scale(group.value))
                            .maxValue(scale(group.maxValue))
                            .normalizedScore(scale(normalizedScore))
                            .contribution(scale(group.value))
                            .build();
                })
                .toList();
    }

    private String operationalStatus(
            Optional<AgentRunReadModel> run,
            SignalQualityCheckResponse signalQualityCheck,
            List<RunInspectorResponse.TriggeredCheckDto> triggeredChecks
    ) {
        if (signalQualityCheck != null && "blocked".equalsIgnoreCase(signalQualityCheck.metricCalculationStatus())) {
            return "blocked";
        }
        boolean blockingViolation = triggeredCheckService.hasBlockingViolation(triggeredChecks);
        String status = run.map(AgentRunReadModel::status).map(this::normalize).orElse("");
        if (blockingViolation && (status.contains("success") || status.contains("completed") || status.contains("pass"))) {
            return "success_with_violations";
        }
        if (blockingViolation) {
            return "violations";
        }
        return run.map(AgentRunReadModel::status).orElse(null);
    }

    private String runtimeVerdict(AgentRunReadModel runModel) {
        if (runModel == null) {
            return null;
        }
        String explicitVerdict = firstNonBlank(runModel.verdict());
        if (explicitVerdict != null) {
            return explicitVerdict;
        }
        String status = normalize(runModel.status());
        if (status.contains("success") || status.contains("completed") || status.contains("pass") || status.contains("accept")) {
            return "pass";
        }
        if (status.contains("fail") || status.contains("error") || status.contains("reject") || status.contains("cancel")) {
            return "fail";
        }
        if (status.contains("run") || status.contains("pending") || status.contains("progress")) {
            return "in_progress";
        }
        return null;
    }

    private List<RunInspectorResponse.SignalValueDto> partitionSignals(
            List<RunInspectorResponse.SignalValueDto> signals,
            String type
    ) {
        return (signals == null ? List.<RunInspectorResponse.SignalValueDto>of() : signals).stream()
                .filter(signal -> type.equalsIgnoreCase(signal.signalType()))
                .toList();
    }

    private List<RunInspectorResponse.MetricImpactDto> mapMetricImpact(
            List<AgentOpsMetricResult> metricResults,
            SignalMetricMappingResponse mappings
    ) {
        Map<String, List<String>> signalCodesByMetric = signalCodesByMetric(mappings);
        return (metricResults == null ? List.<AgentOpsMetricResult>of() : metricResults).stream()
                .sorted(Comparator.comparing(AgentOpsMetricResult::getMetricCode, Comparator.nullsLast(String::compareToIgnoreCase)))
                .map(result -> {
                    Map<String, Object> provenance = safeMap(result.getProvenance());
                    List<String> signalCodes = new ArrayList<>(signalCodesByMetric.getOrDefault(normalize(result.getMetricCode()), List.of()));
                    addIfPresent(signalCodes, firstText(provenance, "rawSignalCode", "sourceSignalCode", "signalCode", null));
                    addIfPresent(signalCodes, firstText(provenance, "derivedSignalCode", "metricCode", null, null));
                    return RunInspectorResponse.MetricImpactDto.builder()
                            .metricResultId(result.getId())
                            .metricCode(result.getMetricCode())
                            .metricName(result.getMetricName())
                            .groupCode(result.getGroupCode())
                            .groupName(result.getGroupName())
                            .rawValue(result.getRawValue())
                            .normalizedScore(scoreRatio(result.getNormalizedScore()))
                            .weightPercent(weightRatio(result.getWeightPercent()))
                            .contribution(scoreRatio(result.getContribution()))
                            .status(result.getStatus())
                            .missingDataReason(result.getMissingDataReason())
                            .signalCodes(signalCodes.stream().filter(Objects::nonNull).distinct().toList())
                            .provenance(provenance)
                            .build();
                })
                .toList();
    }

    private Map<String, List<String>> signalCodesByMetric(SignalMetricMappingResponse mappings) {
        if (mappings == null || mappings.items() == null) {
            return Map.of();
        }
        Map<String, Set<String>> result = new LinkedHashMap<>();
        for (SignalMetricMappingResponse.SignalMetricMappingRowDto mapping : mappings.items()) {
            if (mapping.finalMetric() == null || mapping.finalMetric().code() == null) {
                continue;
            }
            Set<String> codes = result.computeIfAbsent(normalize(mapping.finalMetric().code()), ignored -> new LinkedHashSet<>());
            if (mapping.rawSignals() != null) {
                mapping.rawSignals().stream()
                        .map(SignalMetricMappingResponse.SignalNodeDto::code)
                        .filter(Objects::nonNull)
                        .forEach(codes::add);
            }
            if (mapping.derivedSignal() != null && mapping.derivedSignal().code() != null) {
                codes.add(mapping.derivedSignal().code());
            }
        }
        return result.entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, entry -> List.copyOf(entry.getValue()), (left, right) -> left, LinkedHashMap::new));
    }

    private List<RunInspectorResponse.EvidenceDto> mapEvidence(List<AgentOpsEvidenceArtifact> artifacts) {
        return (artifacts == null ? List.<AgentOpsEvidenceArtifact>of() : artifacts).stream()
                .map(artifact -> RunInspectorResponse.EvidenceDto.builder()
                        .id(artifact.getId())
                        .runId(artifact.getRunId())
                        .artifactType(artifact.getArtifactType())
                        .name(artifact.getName())
                        .uri(artifact.getUri())
                        .contentHash(artifact.getContentHash())
                        .metadata(safeMap(artifact.getMetadata()))
                        .createdAt(artifact.getCreatedAt())
                        .build())
                .toList();
    }

    private List<RunInspectorResponse.TabSummaryDto> buildTabs(
            List<RunInspectorResponse.SignalValueDto> rawSignals,
            List<RunInspectorResponse.SignalValueDto> derivedSignals,
            List<RunInspectorResponse.TraceEventDto> traceEvents,
            List<RunInspectorResponse.ToolCallDto> toolCalls,
            List<RunInspectorResponse.EvidenceDto> evidence,
            List<RunInspectorResponse.MetricImpactDto> metricsImpact
    ) {
        return List.of(
                tab("raw_signals", "Сырые сигналы", rawSignals.size()),
                tab("derived_signals", "Производные сигналы", derivedSignals.size()),
                tab("trace_events", "События трассировки", traceEvents.size()),
                tab("tool_calls", "Вызовы инструментов", toolCalls.size()),
                tab("evidence", "Доказательства", evidence.size()),
                tab("metrics_impact", "Влияние метрик", metricsImpact.size())
        );
    }

    private RunInspectorResponse.TabSummaryDto tab(String code, String label, int count) {
        return RunInspectorResponse.TabSummaryDto.builder()
                .code(code)
                .label(label)
                .count(count)
                .status(count > 0 ? "ready" : "empty")
                .build();
    }

    private RunInspectorResponse.SelectedContextDto buildSelectedContext(
            String selectedSignalCode,
            String selectedMetricCode,
            List<RunInspectorResponse.SignalValueDto> signals,
            List<RunInspectorResponse.MetricImpactDto> metrics,
            List<RunInspectorResponse.TraceEventDto> traceEvents,
            List<RunInspectorResponse.EvidenceDto> evidence
    ) {
        RunInspectorResponse.SignalValueDto selectedSignal = findSignal(signals, selectedSignalCode)
                .orElseGet(() -> selectedMetricCode == null ? null : signals.stream()
                        .filter(signal -> signal.usedMetricCodes() != null && signal.usedMetricCodes().stream()
                                .anyMatch(metric -> metric.equalsIgnoreCase(selectedMetricCode)))
                        .findFirst()
                        .orElse(null));
        RunInspectorResponse.MetricImpactDto selectedMetric = findMetric(metrics, selectedMetricCode)
                .orElseGet(() -> selectedSignal == null || selectedSignal.usedMetricCodes() == null || selectedSignal.usedMetricCodes().isEmpty()
                        ? null
                        : findMetric(metrics, selectedSignal.usedMetricCodes().getFirst()).orElse(null));
        String effectiveSignalCode = selectedSignal == null ? selectedSignalCode : selectedSignal.code();
        String effectiveMetricCode = selectedMetric == null ? selectedMetricCode : selectedMetric.metricCode();
        List<RunInspectorResponse.TraceEventDto> relatedTrace = relatedTrace(traceEvents, effectiveSignalCode, effectiveMetricCode);
        List<RunInspectorResponse.EvidenceDto> relatedEvidence = relatedEvidence(evidence, effectiveSignalCode, effectiveMetricCode);
        List<String> notes = new ArrayList<>();
        if (selectedSignal == null && selectedSignalCode != null && !selectedSignalCode.isBlank()) {
            notes.add("Выбранный сигнал не найден для этого запуска.");
        }
        if (selectedMetric == null && selectedMetricCode != null && !selectedMetricCode.isBlank()) {
            notes.add("Выбранная метрика не найдена для этого запуска.");
        }
        return RunInspectorResponse.SelectedContextDto.builder()
                .selectedSignalCode(effectiveSignalCode)
                .selectedMetricCode(effectiveMetricCode)
                .signal(selectedSignal)
                .metric(selectedMetric)
                .traceEvents(relatedTrace)
                .evidence(relatedEvidence)
                .notes(notes)
                .build();
    }

    private Optional<RunInspectorResponse.SignalValueDto> findSignal(List<RunInspectorResponse.SignalValueDto> signals, String code) {
        if (code == null || code.isBlank()) {
            return Optional.empty();
        }
        return signals.stream()
                .filter(signal -> code.equalsIgnoreCase(signal.code()))
                .findFirst();
    }

    private Optional<RunInspectorResponse.MetricImpactDto> findMetric(List<RunInspectorResponse.MetricImpactDto> metrics, String code) {
        if (code == null || code.isBlank()) {
            return Optional.empty();
        }
        return metrics.stream()
                .filter(metric -> code.equalsIgnoreCase(metric.metricCode()))
                .findFirst();
    }

    private List<RunInspectorResponse.TraceEventDto> relatedTrace(
            List<RunInspectorResponse.TraceEventDto> traceEvents,
            String signalCode,
            String metricCode
    ) {
        if ((signalCode == null || signalCode.isBlank()) && (metricCode == null || metricCode.isBlank())) {
            return List.of();
        }
        return traceEvents.stream()
                .filter(event -> payloadContains(event.payload(), signalCode) || payloadContains(event.payload(), metricCode)
                        || containsIgnoreCase(event.name(), signalCode)
                        || containsIgnoreCase(event.name(), metricCode))
                .limit(10)
                .toList();
    }

    private List<RunInspectorResponse.EvidenceDto> relatedEvidence(
            List<RunInspectorResponse.EvidenceDto> evidence,
            String signalCode,
            String metricCode
    ) {
        return evidence.stream()
                .filter(item -> payloadContains(item.metadata(), signalCode) || payloadContains(item.metadata(), metricCode)
                        || containsIgnoreCase(item.name(), signalCode)
                        || containsIgnoreCase(item.name(), metricCode)
                        || containsIgnoreCase(item.uri(), signalCode)
                        || containsIgnoreCase(item.uri(), metricCode))
                .limit(10)
                .toList();
    }

    private boolean payloadContains(Map<String, Object> payload, String needle) {
        return needle != null
                && !needle.isBlank()
                && payload != null
                && payload.toString().toLowerCase(Locale.ROOT).contains(needle.toLowerCase(Locale.ROOT));
    }

    private boolean containsIgnoreCase(String value, String needle) {
        return value != null && needle != null && !needle.isBlank() && value.toLowerCase(Locale.ROOT).contains(needle.toLowerCase(Locale.ROOT));
    }

    private Map<String, Object> safeMap(io.r2dbc.postgresql.codec.Json json) {
        try {
            return jsonService.toMap(json);
        } catch (RuntimeException ignored) {
            return Map.of();
        }
    }

    private Map<String, BigDecimal> safeBigDecimalMap(io.r2dbc.postgresql.codec.Json json) {
        Map<String, Object> raw = safeMap(json);
        Map<String, BigDecimal> result = new LinkedHashMap<>();
        raw.forEach((key, value) -> {
            BigDecimal number = number(value);
            if (key != null && number != null) {
                result.put(key, number);
            }
        });
        return result;
    }

    private String firstText(
            Map<String, Object> values,
            String key1,
            String key2,
            String key3,
            String key4,
            String key5,
            String fallback
    ) {
        for (String key : new String[]{key1, key2, key3, key4, key5}) {
            if (key != null && values.containsKey(key) && values.get(key) != null && !values.get(key).toString().isBlank()) {
                return values.get(key).toString();
            }
        }
        return fallback;
    }

    private String firstText(Map<String, Object> values, String key1, String key2, String key3, String fallback) {
        for (String key : new String[]{key1, key2, key3}) {
            if (key != null && values.containsKey(key) && values.get(key) != null && !values.get(key).toString().isBlank()) {
                return values.get(key).toString();
            }
        }
        return fallback;
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private void addIfPresent(List<String> values, String value) {
        if (value != null && !value.isBlank()) {
            values.add(value);
        }
    }

    private BigDecimal scoreRatio(BigDecimal value) {
        if (value == null) {
            return null;
        }
        if (value.compareTo(BigDecimal.ONE) > 0) {
            return value.divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP);
        }
        return value;
    }

    private BigDecimal weightRatio(BigDecimal value) {
        return scoreRatio(value);
    }

    private BigDecimal number(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue());
        }
        try {
            return new BigDecimal(value.toString().replace(",", "").trim());
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private BigDecimal scale(BigDecimal value) {
        return value == null ? null : value.setScale(6, RoundingMode.HALF_UP);
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private static final class MutableGroupScore {
        private final String code;
        private final String label;
        private BigDecimal value = BigDecimal.ZERO;
        private BigDecimal maxValue = BigDecimal.ZERO;

        private MutableGroupScore(String code, String label) {
            this.code = code;
            this.label = label;
        }
    }
}
