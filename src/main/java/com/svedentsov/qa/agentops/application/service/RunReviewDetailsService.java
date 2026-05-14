package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.svedentsov.qa.agentops.api.dto.response.RunInspectorResponse;
import com.svedentsov.qa.agentops.api.dto.response.RunReviewDetailsResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsRunLineageEvent;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsRunLineageEventRepository;
import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsRunReadModelRepository;
import com.svedentsov.qa.agentops.domain.runinspector.entity.AgentOpsRunSignalValue;
import com.svedentsov.qa.agentops.domain.runinspector.repository.AgentOpsRunSignalValueRepository;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoreVerdictThresholds;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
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
public class RunReviewDetailsService {

    private static final TypeReference<List<ScoringSimulationResponse.MetricScoreDto>> METRIC_SCORE_LIST =
            new TypeReference<>() {
            };
    private static final TypeReference<List<ScoringSimulationResponse.HardGateResultDto>> HARD_GATE_LIST =
            new TypeReference<>() {
            };

    private final RunInspectorService runInspectorService;
    private final AgentOpsRunReadModelRepository runReadModelRepository;
    private final AgentOpsScorecardRepository scorecardRepository;
    private final AgentOpsRunLineageEventRepository lineageEventRepository;
    private final AgentOpsRunSignalValueRepository signalValueRepository;
    private final AgentOpsEvaluationModelVersionRepository versionRepository;
    private final ScoreVerdictThresholdService thresholdService;
    private final AgentOpsJsonService jsonService;

    public Mono<RunReviewDetailsResponse> getRunReviewDetails(
            UUID runId,
            UUID modelVersionId,
            UUID projectId,
            String selectedMetricCode,
            String selectedSignalCode,
            boolean includeTracePayload
    ) {
        if (runId == null) {
            return Mono.error(new IllegalArgumentException("runId is required"));
        }

        Mono<RunInspectorResponse> inspectorMono = runInspectorService.getRunInspector(
                runId,
                modelVersionId,
                projectId,
                selectedSignalCode,
                selectedMetricCode,
                includeTracePayload
        );
        Mono<Optional<AgentRunReadModel>> runMono = runReadModelRepository.findRunById(runId, projectId)
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty());
        Mono<Optional<AgentOpsScorecard>> scorecardMono = scorecardRepository.findLatestByRunId(runId)
                .filter(scorecard -> modelVersionId == null || modelVersionId.equals(scorecard.getModelVersionId()))
                .filter(scorecard -> projectId == null || projectId.equals(scorecard.getProjectId()))
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty());
        Mono<List<AgentOpsRunSignalValue>> reviewerSignalsMono = signalValueRepository.findByRunIdOrderByObservedAtAsc(runId)
                .filter(signal -> normalize(signal.getSignalCode()).startsWith("reviewer_"))
                .collectList();

        return Mono.zip(inspectorMono, runMono, scorecardMono, reviewerSignalsMono)
                .flatMap(tuple -> {
                    RunInspectorResponse inspector = tuple.getT1();
                    Optional<AgentRunReadModel> run = tuple.getT2();
                    Optional<AgentOpsScorecard> scorecard = tuple.getT3();
                    UUID resolvedScorecardId = firstNonNull(
                            inspector.runHeader() == null ? null : inspector.runHeader().scorecardId(),
                            scorecard.map(AgentOpsScorecard::getId).orElse(null)
                    );
                    UUID resolvedModelVersionId = firstNonNull(
                            modelVersionId,
                            inspector.runHeader() == null ? null : inspector.runHeader().modelVersionId(),
                            scorecard.map(AgentOpsScorecard::getModelVersionId).orElse(null)
                    );
                    Mono<List<AgentOpsRunLineageEvent>> lineageMono = resolvedScorecardId == null
                            ? lineageEventRepository.findByRunIdOrderByEventTimeAsc(runId).collectList()
                            : lineageEventRepository.findByScorecardIdOrderByEventTimeAsc(resolvedScorecardId).collectList();
                    Mono<ScoreVerdictThresholds> thresholdsMono = resolveThresholds(resolvedModelVersionId);
                    return Mono.zip(lineageMono, thresholdsMono)
                            .map(extra -> buildResponse(
                                    runId,
                                    inspector,
                                    run,
                                    scorecard.orElse(null),
                                    tuple.getT4(),
                                    extra.getT1(),
                                    extra.getT2(),
                                    selectedMetricCode,
                                    selectedSignalCode,
                                    includeTracePayload
                            ));
                });
    }

    private Mono<ScoreVerdictThresholds> resolveThresholds(UUID modelVersionId) {
        if (modelVersionId == null) {
            return Mono.just(thresholdService.defaults());
        }
        return versionRepository.findById(modelVersionId)
                .map(version -> thresholdService.resolve(version.getVerdictThresholds()))
                .defaultIfEmpty(thresholdService.defaults());
    }

    private RunReviewDetailsResponse buildResponse(
            UUID runId,
            RunInspectorResponse inspector,
            Optional<AgentRunReadModel> run,
            AgentOpsScorecard scorecard,
            List<AgentOpsRunSignalValue> reviewerSignals,
            List<AgentOpsRunLineageEvent> lineageEvents,
            ScoreVerdictThresholds thresholds,
            String selectedMetricCode,
            String selectedSignalCode,
            boolean includeTracePayload
    ) {
        List<ScoringSimulationResponse.MetricScoreDto> metricScores = scorecard == null
                ? List.of()
                : jsonService.read(scorecard.getMetricScores(), METRIC_SCORE_LIST, List.of());
        List<ScoringSimulationResponse.HardGateResultDto> hardGates = scorecard == null
                ? List.of()
                : jsonService.read(scorecard.getHardGateResults(), HARD_GATE_LIST, List.of());
        ReviewerSummary reviewerSummary = reviewerSummary(reviewerSignals);
        RunReviewDetailsResponse.HeaderDto header = buildHeader(inspector, run, thresholds);
        List<RunReviewDetailsResponse.TraceEventDto> trace = buildTrace(inspector.traceEvents(), includeTracePayload);
        List<RunReviewDetailsResponse.ToolCallDto> toolCalls = buildToolCalls(inspector.toolCalls(), includeTracePayload);
        List<RunReviewDetailsResponse.EvidenceDto> evidence = buildEvidence(inspector.evidence(), lineageEvents);
        List<RunReviewDetailsResponse.MetricRowDto> metrics = buildMetrics(
                inspector.metricsImpact(),
                metricScores,
                hardGates,
                lineageEvents,
                evidence,
                trace
        );
        RunReviewDetailsResponse.ScorePanelDto scorePanel = buildScorePanel(
                inspector,
                hardGates,
                thresholds,
                reviewerSummary
        );
        return RunReviewDetailsResponse.builder()
                .header(header)
                .tabs(buildTabs(metrics, trace, toolCalls, evidence, reviewerSummary))
                .metrics(metrics)
                .scorePanel(scorePanel)
                .trace(trace)
                .toolCalls(toolCalls)
                .output(buildOutput(run, inspector))
                .evidence(evidence)
                .reviewerNotes(reviewerSummary.toDto())
                .linkedContext(buildLinkedContext(header, selectedMetricCode, selectedSignalCode))
                .pageMeta(RunReviewDetailsResponse.PageMetaDto.builder()
                        .generatedAt(OffsetDateTime.now(ZoneOffset.UTC))
                        .includeTracePayload(includeTracePayload)
                        .metricCount(metrics.size())
                        .traceEventCount(trace.size())
                        .toolCallCount(toolCalls.size())
                        .evidenceCount(evidence.size())
                        .reviewerInputAvailable(reviewerSummary.hasInput())
                        .build())
                .build();
    }

    private RunReviewDetailsResponse.HeaderDto buildHeader(
            RunInspectorResponse inspector,
            Optional<AgentRunReadModel> run,
            ScoreVerdictThresholds thresholds
    ) {
        RunInspectorResponse.RunHeaderDto source = inspector.runHeader();
        BigDecimal score = scoreRatio(firstNonNull(
                inspector.scoreSummary() == null ? null : inspector.scoreSummary().adjustedScore(),
                inspector.scoreSummary() == null ? null : inspector.scoreSummary().totalScore(),
                source == null ? null : source.adjustedScore(),
                source == null ? null : source.totalScore()
        ));
        BigDecimal confidence = scoreRatio(firstNonNull(
                source == null ? null : source.confidence(),
                inspector.scoreSummary() == null ? null : inspector.scoreSummary().confidence()
        ));
        UUID runId = source == null ? run.map(AgentRunReadModel::id).orElse(null) : source.runId();
        return RunReviewDetailsResponse.HeaderDto.builder()
                .runId(runId)
                .displayRunId(displayRunId(runId))
                .scorecardId(source == null ? null : source.scorecardId())
                .modelVersionId(source == null ? null : source.modelVersionId())
                .projectId(source == null ? null : source.projectId())
                .agentName(firstNonBlank(source == null ? null : source.agentName(), run.map(AgentRunReadModel::agentName).orElse(null)))
                .agentLevel(firstNonBlank(source == null ? null : source.agentLevel(), run.map(AgentRunReadModel::agentLevel).orElse(null)))
                .scenario(source == null ? null : source.scenario())
                .modelName(firstNonBlank(source == null ? null : source.modelName(), run.map(AgentRunReadModel::modelName).orElse(null)))
                .environment(source == null ? null : source.environment())
                .startedAt(source == null ? run.map(AgentRunReadModel::startedAt).orElse(null) : source.startedAt())
                .durationMs(source == null ? run.map(AgentRunReadModel::durationMs).orElse(null) : source.durationMs())
                .costUsd(source == null ? run.map(AgentRunReadModel::costUsd).map(BigDecimal::valueOf).orElse(null) : source.costUsd())
                .inputTokens(source == null ? run.map(AgentRunReadModel::inputTokens).orElse(null) : source.inputTokens())
                .outputTokens(source == null ? run.map(AgentRunReadModel::outputTokens).orElse(null) : source.outputTokens())
                .totalTokens(source == null ? run.map(AgentRunReadModel::totalTokens).orElse(null) : source.totalTokens())
                .status(source == null ? run.map(AgentRunReadModel::status).orElse(null) : source.status())
                .operationalStatus(source == null ? null : source.operationalStatus())
                .verdict(source == null ? null : source.verdict())
                .score(score)
                .confidence(confidence == null ? scoreRatio(thresholds.passThreshold()) : confidence)
                .build();
    }

    private List<RunReviewDetailsResponse.TabDto> buildTabs(
            List<RunReviewDetailsResponse.MetricRowDto> metrics,
            List<RunReviewDetailsResponse.TraceEventDto> trace,
            List<RunReviewDetailsResponse.ToolCallDto> toolCalls,
            List<RunReviewDetailsResponse.EvidenceDto> evidence,
            ReviewerSummary reviewerSummary
    ) {
        return List.of(
                tab("metrics", "Метрики", metrics.size()),
                tab("trace", "Трасса", trace.size()),
                tab("tool_calls", "Вызовы инструментов", toolCalls.size()),
                tab("output", "Ответ", 1),
                tab("evidence", "Доказательства", evidence.size()),
                tab("reviewer_notes", "Ревьюер", reviewerSummary.hasInput() ? 1 : 0)
        );
    }

    private RunReviewDetailsResponse.TabDto tab(String code, String label, int count) {
        return RunReviewDetailsResponse.TabDto.builder()
                .code(code)
                .label(label)
                .count(count)
                .status(count > 0 ? "ready" : "empty")
                .build();
    }

    private List<RunReviewDetailsResponse.MetricRowDto> buildMetrics(
            List<RunInspectorResponse.MetricImpactDto> impacts,
            List<ScoringSimulationResponse.MetricScoreDto> metricScores,
            List<ScoringSimulationResponse.HardGateResultDto> hardGates,
            List<AgentOpsRunLineageEvent> lineageEvents,
            List<RunReviewDetailsResponse.EvidenceDto> evidence,
            List<RunReviewDetailsResponse.TraceEventDto> trace
    ) {
        Map<String, RunInspectorResponse.MetricImpactDto> impactsByCode = safeList(impacts).stream()
                .filter(metric -> hasText(metric.metricCode()))
                .collect(Collectors.toMap(metric -> normalize(metric.metricCode()), Function.identity(), (left, right) -> left, LinkedHashMap::new));
        Map<String, ScoringSimulationResponse.MetricScoreDto> scoresByCode = safeList(metricScores).stream()
                .filter(metric -> hasText(metric.metricCode()))
                .collect(Collectors.toMap(metric -> normalize(metric.metricCode()), Function.identity(), (left, right) -> left, LinkedHashMap::new));
        Map<String, ScoringSimulationResponse.HardGateResultDto> gatesByCode = safeList(hardGates).stream()
                .filter(gate -> hasText(gate.metricCode()))
                .collect(Collectors.toMap(gate -> normalize(gate.metricCode()), Function.identity(), (left, right) -> left, LinkedHashMap::new));
        Map<String, EvidenceLinks> evidenceByMetric = evidenceByMetric(lineageEvents, evidence);
        Set<String> keys = new LinkedHashSet<>();
        keys.addAll(impactsByCode.keySet());
        keys.addAll(scoresByCode.keySet());
        keys.addAll(gatesByCode.keySet());

        return keys.stream()
                .map(key -> {
                    RunInspectorResponse.MetricImpactDto impact = impactsByCode.get(key);
                    ScoringSimulationResponse.MetricScoreDto score = scoresByCode.get(key);
                    ScoringSimulationResponse.HardGateResultDto gate = gatesByCode.get(key);
                    EvidenceLinks evidenceLinks = evidenceByMetric.getOrDefault(key, new EvidenceLinks());
                    String metricCode = firstNonBlank(
                            impact == null ? null : impact.metricCode(),
                            score == null ? null : score.metricCode(),
                            gate == null ? null : gate.metricCode()
                    );
                    BigDecimal normalizedScore = scoreRatio(firstNonNull(
                            impact == null ? null : impact.normalizedScore(),
                            score == null ? null : score.normalizedScore()
                    ));
                    BigDecimal weight = scoreRatio(firstNonNull(
                            impact == null ? null : impact.weightPercent(),
                            score == null ? null : score.effectiveWeightPercent(),
                            score == null ? null : score.weightPercent()
                    ));
                    BigDecimal contribution = scoreRatio(firstNonNull(
                            impact == null ? null : impact.contribution(),
                            score == null ? null : score.contribution()
                    ));
                    boolean hardGate = gate != null
                            || (impact != null && booleanFrom(impact.provenance(), "hardGate"))
                            || (score != null && score.hardGate());
                    return RunReviewDetailsResponse.MetricRowDto.builder()
                            .metricResultId(impact == null ? null : impact.metricResultId())
                            .metricCode(metricCode)
                            .metricName(firstNonBlank(
                                    impact == null ? null : impact.metricName(),
                                    score == null ? null : score.metricName(),
                                    gate == null ? null : gate.metricName(),
                                    metricCode
                            ))
                            .description(textFrom(impact == null ? null : impact.provenance(), "description", "metricDescription"))
                            .groupCode(firstNonBlank(
                                    impact == null ? null : impact.groupCode(),
                                    score == null ? null : score.groupCode(),
                                    gate == null ? null : gate.groupCode()
                            ))
                            .groupName(firstNonBlank(
                                    impact == null ? null : impact.groupName(),
                                    score == null ? null : score.groupName(),
                                    gate == null ? null : gate.groupName()
                            ))
                            .rawValue(firstNonNull(
                                    impact == null ? null : impact.rawValue(),
                                    score == null ? null : score.rawValue(),
                                    gate == null ? null : gate.rawValue()
                            ))
                            .normalizedScore(normalizedScore)
                            .normalizedScorePercent(percent(normalizedScore))
                            .weightPercent(weight)
                            .contribution(contribution)
                            .contributionLabel(formatContribution(contribution))
                            .thresholdLabel(thresholdLabel(gate))
                            .thresholdPassed(gate == null ? null : gate.passed())
                            .status(firstNonBlank(
                                    gate == null ? null : gate.status(),
                                    impact == null ? null : impact.status(),
                                    score == null ? null : score.status()
                            ))
                            .hardGate(hardGate)
                            .hardGatePassed(hardGate ? gate == null || gate.passed() : null)
                            .evidenceCount(evidenceLinks.evidenceIds.size())
                            .evidenceIds(List.copyOf(evidenceLinks.evidenceIds))
                            .traceEventIds(traceIdsForMetric(trace, metricCode))
                            .signalCodes(signalCodes(impact, evidenceLinks))
                            .reason(firstNonBlank(
                                    gate == null ? null : gate.reason(),
                                    score == null ? null : score.reason(),
                                    impact == null ? null : impact.missingDataReason()
                            ))
                            .provenanceSummary(provenanceSummary(impact == null ? null : impact.provenance()))
                            .build();
                })
                .sorted(Comparator.comparing(
                        RunReviewDetailsResponse.MetricRowDto::contribution,
                        Comparator.nullsLast(Comparator.reverseOrder())
                ))
                .toList();
    }

    private List<RunReviewDetailsResponse.TraceEventDto> buildTrace(
            List<RunInspectorResponse.TraceEventDto> traceEvents,
            boolean includeTracePayload
    ) {
        return safeList(traceEvents).stream()
                .map(event -> {
                    Map<String, Object> payload = event.payload() == null ? Map.of() : event.payload();
                    return RunReviewDetailsResponse.TraceEventDto.builder()
                            .id(event.id())
                            .parentEventId(event.parentEventId())
                            .eventType(uiTraceType(event.eventType(), event.name()))
                            .rawEventType(event.eventType())
                            .name(event.name())
                            .status(event.status())
                            .startedAt(event.startedAt())
                            .completedAt(event.completedAt())
                            .offsetMs(event.offsetMs())
                            .durationMs(event.durationMs())
                            .inputSummary(textFrom(payload, "inputSummary", "arguments", "request"))
                            .outputSummary(textFrom(payload, "outputSummary", "result", "response"))
                            .errorMessage(textFrom(payload, "errorMessage", "error", "exception"))
                            .payloadPreview(payloadPreview(payload))
                            .payload(includeTracePayload ? payload : Map.of())
                            .build();
                })
                .toList();
    }

    private List<RunReviewDetailsResponse.ToolCallDto> buildToolCalls(
            List<RunInspectorResponse.ToolCallDto> toolCalls,
            boolean includeTracePayload
    ) {
        return safeList(toolCalls).stream()
                .map(call -> {
                    Map<String, Object> payload = call.payload() == null ? Map.of() : call.payload();
                    return RunReviewDetailsResponse.ToolCallDto.builder()
                            .id(call.id())
                            .name(call.name())
                            .status(call.status())
                            .startedAt(call.startedAt())
                            .offsetMs(call.offsetMs())
                            .durationMs(call.durationMs())
                            .inputSummary(firstNonBlank(call.inputSummary(), textFrom(payload, "inputSummary", "arguments", "request")))
                            .outputSummary(firstNonBlank(call.outputSummary(), textFrom(payload, "outputSummary", "result", "response")))
                            .errorMessage(firstNonBlank(call.errorMessage(), textFrom(payload, "errorMessage", "error", "exception")))
                            .payloadPreview(payloadPreview(payload))
                            .payload(includeTracePayload ? payload : Map.of())
                            .build();
                })
                .toList();
    }

    private List<RunReviewDetailsResponse.EvidenceDto> buildEvidence(
            List<RunInspectorResponse.EvidenceDto> sourceEvidence,
            List<AgentOpsRunLineageEvent> lineageEvents
    ) {
        Map<UUID, EvidenceLinks> linksByEvidence = new LinkedHashMap<>();
        for (AgentOpsRunLineageEvent event : safeList(lineageEvents)) {
            if (event.getEvidenceArtifactId() == null) {
                continue;
            }
            EvidenceLinks links = linksByEvidence.computeIfAbsent(event.getEvidenceArtifactId(), ignored -> new EvidenceLinks());
            addIfPresent(links.metricCodes, event.getMetricCode());
            addIfPresent(links.signalCodes, event.getRawSignalCode());
            addIfPresent(links.signalCodes, event.getDerivedSignalCode());
        }
        return safeList(sourceEvidence).stream()
                .map(evidence -> {
                    EvidenceLinks links = linksByEvidence.getOrDefault(evidence.id(), new EvidenceLinks());
                    Map<String, Object> metadata = evidence.metadata() == null ? Map.of() : evidence.metadata();
                    addIfPresent(links.metricCodes, textFrom(metadata, "metricCode", "metric_code"));
                    addIfPresent(links.signalCodes, textFrom(metadata, "signalCode", "signal_code", "rawSignalCode"));
                    return RunReviewDetailsResponse.EvidenceDto.builder()
                            .id(evidence.id())
                            .artifactType(evidence.artifactType())
                            .name(evidence.name())
                            .uri(evidence.uri())
                            .contentHash(evidence.contentHash())
                            .createdAt(evidence.createdAt())
                            .metricCodes(List.copyOf(links.metricCodes))
                            .signalCodes(List.copyOf(links.signalCodes))
                            .metadataPreview(payloadPreview(metadata))
                            .metadata(metadata)
                            .build();
                })
                .toList();
    }

    private RunReviewDetailsResponse.OutputDto buildOutput(
            Optional<AgentRunReadModel> run,
            RunInspectorResponse inspector
    ) {
        Map<String, Object> rawInput = run.map(AgentRunReadModel::inputPayload).map(this::safeMap).orElse(Map.of());
        Map<String, Object> rawOutput = run.map(AgentRunReadModel::outputResult).map(this::safeMap).orElse(Map.of());
        return RunReviewDetailsResponse.OutputDto.builder()
                .inputPreview(firstNonBlank(
                        textFrom(rawInput, "message", "query", "prompt", "userInput"),
                        payloadPreview(rawInput)
                ))
                .finalAnswer(firstNonBlank(
                        textFrom(rawOutput, "response", "answer", "finalAnswer", "final_answer", "summary"),
                        textFrom(nestedMap(rawOutput, "data"), "response", "answer", "summary"),
                        textFrom(nestedMap(rawOutput, "details"), "response", "answer", "summary"),
                        payloadPreview(rawOutput)
                ))
                .rawInput(rawInput)
                .rawOutput(rawOutput)
                .dialogMessages(dialogMessages(rawInput, rawOutput))
                .modelUsage(modelUsage(inspector.runHeader(), rawOutput))
                .build();
    }

    private RunReviewDetailsResponse.ScorePanelDto buildScorePanel(
            RunInspectorResponse inspector,
            List<ScoringSimulationResponse.HardGateResultDto> hardGates,
            ScoreVerdictThresholds thresholds,
            ReviewerSummary reviewerSummary
    ) {
        BigDecimal score = scoreRatio(firstNonNull(
                inspector.scoreSummary() == null ? null : inspector.scoreSummary().adjustedScore(),
                inspector.scoreSummary() == null ? null : inspector.scoreSummary().totalScore(),
                inspector.runHeader() == null ? null : inspector.runHeader().adjustedScore(),
                inspector.runHeader() == null ? null : inspector.runHeader().totalScore()
        ));
        List<RunReviewDetailsResponse.HardGateViolationDto> violations = safeList(hardGates).stream()
                .filter(gate -> !gate.passed())
                .map(gate -> RunReviewDetailsResponse.HardGateViolationDto.builder()
                        .metricCode(gate.metricCode())
                        .metricName(gate.metricName())
                        .thresholdLabel(thresholdLabel(gate))
                        .actualValue(firstNonNull(gate.actualValue(), gate.rawValue()))
                        .status(gate.status())
                        .reason(gate.reason())
                        .build())
                .toList();
        int total = hardGates == null ? 0 : hardGates.size();
        int passed = (int) safeList(hardGates).stream().filter(ScoringSimulationResponse.HardGateResultDto::passed).count();
        BigDecimal passThreshold = scoreRatio(thresholds.passThreshold());
        return RunReviewDetailsResponse.ScorePanelDto.builder()
                .score(score)
                .maxScore(BigDecimal.ONE.setScale(3, RoundingMode.HALF_UP))
                .scorePercent(percent(score))
                .passThreshold(passThreshold)
                .verdict(inspector.runHeader() == null ? null : inspector.runHeader().verdict())
                .confidence(scoreRatio(inspector.runHeader() == null ? null : inspector.runHeader().confidence()))
                .hardGatesPassed(passed)
                .hardGatesTotal(total)
                .hardGateViolations(violations.size())
                .hardGateViolationDetails(violations)
                .reviewerDecision(reviewerSummary.decision)
                .reviewerId(reviewerSummary.reviewerId)
                .reviewedAt(reviewerSummary.reviewedAt)
                .reviewerComment(reviewerSummary.comment)
                .reviewerScore(reviewerSummary.score)
                .decisionExplanation(decisionExplanation(score, passThreshold, violations.size(), total))
                .build();
    }

    private RunReviewDetailsResponse.LinkedContextDto buildLinkedContext(
            RunReviewDetailsResponse.HeaderDto header,
            String selectedMetricCode,
            String selectedSignalCode
    ) {
        UUID runId = header.runId();
        String baseQuery = buildQuery(header.modelVersionId(), header.projectId(), selectedMetricCode, selectedSignalCode);
        return RunReviewDetailsResponse.LinkedContextDto.builder()
                .runId(runId)
                .scorecardId(header.scorecardId())
                .modelVersionId(header.modelVersionId())
                .projectId(header.projectId())
                .selectedMetricCode(selectedMetricCode)
                .selectedSignalCode(selectedSignalCode)
                .inspectorPath("/agentops/run-inspector?runId=" + runId + baseQuery)
                .lineagePath("/agentops/run-lineage?runId=" + runId + baseQuery)
                .evaluationPanelPath("/agentops/evaluation-panel?runId=" + runId + baseQuery)
                .build();
    }

    private ReviewerSummary reviewerSummary(List<AgentOpsRunSignalValue> signals) {
        ReviewerSummary summary = new ReviewerSummary();
        safeList(signals).stream()
                .sorted(Comparator.comparing(
                        this::signalObservedAt,
                        Comparator.nullsLast(Comparator.naturalOrder())
                ))
                .forEach(signal -> applyReviewerSignal(summary, signal));
        return summary;
    }

    @SuppressWarnings("unchecked")
    private void applyReviewerSignal(ReviewerSummary summary, AgentOpsRunSignalValue signal) {
        String code = normalize(signal.getSignalCode());
        Object value = signalValue(signal);
        Map<String, Object> provenance = safeMap(signal.getProvenance());
        summary.reviewedAt = firstNonNull(parseOffset(text(valueFromMap(value, "reviewedAt"))), signal.getObservedAt(), summary.reviewedAt);
        summary.reviewerId = firstNonBlank(text(valueFromMap(value, "reviewerId")), textFrom(provenance, "reviewerId", "createdBy"), summary.reviewerId);
        summary.qualityStatus = firstNonBlank(signal.getQualityStatus(), summary.qualityStatus);
        summary.provenance.putAll(provenance);
        summary.usedMetricCodes = jsonService.toStringList(signal.getUsedMetricCodes());
        if ("reviewer_decision".equals(code)) {
            summary.decision = firstNonBlank(text(valueFromMap(value, "decision")), text(value), summary.decision);
            summary.comment = firstNonBlank(text(valueFromMap(value, "comment")), summary.comment);
            summary.score = firstNonNull(number(valueFromMap(value, "score")), signal.getNumericValue(), summary.score);
        } else if ("reviewer_comment".equals(code)) {
            summary.comment = firstNonBlank(text(value), summary.comment);
        } else if ("reviewer_score".equals(code)) {
            summary.score = firstNonNull(signal.getNumericValue(), number(value), summary.score);
        } else if ("reviewer_flags".equals(code) && value instanceof List<?> list) {
            summary.flags = list.stream().map(String::valueOf).toList();
        } else if ("reviewer_id".equals(code)) {
            summary.reviewerId = firstNonBlank(text(value), summary.reviewerId);
        } else if ("reviewed_at".equals(code)) {
            summary.reviewedAt = firstNonNull(parseOffset(text(value)), summary.reviewedAt);
        }
    }

    private Object signalValue(AgentOpsRunSignalValue signal) {
        Map<String, Object> payload = safeMap(signal.getValue());
        if (payload.containsKey("value")) {
            return payload.get("value");
        }
        return payload;
    }

    private OffsetDateTime signalObservedAt(AgentOpsRunSignalValue signal) {
        return signal.getObservedAt() == null ? signal.getCreatedAt() : signal.getObservedAt();
    }

    private Map<String, EvidenceLinks> evidenceByMetric(
            List<AgentOpsRunLineageEvent> lineageEvents,
            List<RunReviewDetailsResponse.EvidenceDto> evidence
    ) {
        Map<String, EvidenceLinks> result = new LinkedHashMap<>();
        for (AgentOpsRunLineageEvent event : safeList(lineageEvents)) {
            String metricCode = normalize(event.getMetricCode());
            if (metricCode.isBlank()) {
                continue;
            }
            EvidenceLinks links = result.computeIfAbsent(metricCode, ignored -> new EvidenceLinks());
            if (event.getEvidenceArtifactId() != null) {
                links.evidenceIds.add(event.getEvidenceArtifactId().toString());
            }
            addIfPresent(links.signalCodes, event.getRawSignalCode());
            addIfPresent(links.signalCodes, event.getDerivedSignalCode());
        }
        for (RunReviewDetailsResponse.EvidenceDto item : safeList(evidence)) {
            for (String metricCode : item.metricCodes() == null ? List.<String>of() : item.metricCodes()) {
                EvidenceLinks links = result.computeIfAbsent(normalize(metricCode), ignored -> new EvidenceLinks());
                if (item.id() != null) {
                    links.evidenceIds.add(item.id().toString());
                }
                links.signalCodes.addAll(item.signalCodes() == null ? List.of() : item.signalCodes());
            }
        }
        return result;
    }

    private List<String> signalCodes(RunInspectorResponse.MetricImpactDto impact, EvidenceLinks evidenceLinks) {
        LinkedHashSet<String> codes = new LinkedHashSet<>();
        if (impact != null && impact.signalCodes() != null) {
            codes.addAll(impact.signalCodes());
        }
        codes.addAll(evidenceLinks.signalCodes);
        return List.copyOf(codes);
    }

    private List<String> traceIdsForMetric(List<RunReviewDetailsResponse.TraceEventDto> trace, String metricCode) {
        if (!hasText(metricCode)) {
            return List.of();
        }
        return safeList(trace).stream()
                .filter(event -> containsIgnoreCase(event.name(), metricCode)
                        || containsIgnoreCase(event.payloadPreview(), metricCode)
                        || (event.payload() != null && containsIgnoreCase(event.payload().toString(), metricCode)))
                .map(RunReviewDetailsResponse.TraceEventDto::id)
                .filter(Objects::nonNull)
                .map(UUID::toString)
                .limit(10)
                .toList();
    }

    private String uiTraceType(String eventType, String name) {
        String raw = normalize(firstNonBlank(eventType, name));
        if (raw.contains("user") || raw.contains("input") || raw.contains("prompt")) {
            return "user_input";
        }
        if (raw.contains("start")) {
            return "agent_start";
        }
        if (raw.contains("tool") && (raw.contains("result") || raw.contains("response"))) {
            return "tool_result";
        }
        if (raw.contains("tool")) {
            return "tool_call";
        }
        if (raw.contains("reason")) {
            return "agent_reasoning";
        }
        if (raw.contains("output") || raw.contains("answer") || raw.contains("response")) {
            return "agent_output";
        }
        if (raw.contains("error") || raw.contains("fail")) {
            return "error";
        }
        return firstNonBlank(eventType, "trace_event");
    }

    private String decisionExplanation(BigDecimal score, BigDecimal passThreshold, int violations, int gatesTotal) {
        if (score == null) {
            return "Итоговый балл недоступен, требуется проверить scorecard и исходные сигналы.";
        }
        if (violations > 0) {
            return "Обнаружены нарушения hard gates: " + violations + " из " + gatesTotal + ". Требуется ручная проверка перед принятием результата.";
        }
        if (passThreshold != null && score.compareTo(passThreshold) >= 0) {
            return "Все обязательные hard gate метрики пройдены. Итоговый балл " + plain(score) + " не ниже порога PASS " + plain(passThreshold) + ".";
        }
        return "Hard gate нарушений нет, но итоговый балл " + plain(score) + " ниже порога PASS " + plain(passThreshold) + ".";
    }

    private String thresholdLabel(ScoringSimulationResponse.HardGateResultDto gate) {
        if (gate == null) {
            return null;
        }
        if (hasText(gate.thresholdLabel())) {
            return gate.thresholdLabel();
        }
        if (gate.failThreshold() != null) {
            return firstNonBlank(gate.operator(), ">=") + " " + plain(gate.failThreshold());
        }
        return null;
    }

    private Map<String, Object> modelUsage(RunInspectorResponse.RunHeaderDto header, Map<String, Object> rawOutput) {
        Map<String, Object> usage = new LinkedHashMap<>();
        Map<String, Object> outputUsage = nestedMap(rawOutput, "usage");
        usage.putAll(outputUsage);
        if (header != null) {
            putIfPresent(usage, "modelName", header.modelName());
            putIfPresent(usage, "costUsd", header.costUsd());
            putIfPresent(usage, "inputTokens", header.inputTokens());
            putIfPresent(usage, "outputTokens", header.outputTokens());
            putIfPresent(usage, "totalTokens", header.totalTokens());
        }
        usage.values().removeIf(Objects::isNull);
        return usage;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> dialogMessages(Map<String, Object> rawInput, Map<String, Object> rawOutput) {
        Object messages = firstNonNull(rawInput.get("messages"), rawOutput.get("messages"));
        if (!(messages instanceof List<?> list)) {
            return List.of();
        }
        return list.stream()
                .filter(Map.class::isInstance)
                .map(item -> (Map<String, Object>) new LinkedHashMap<>((Map<String, Object>) item))
                .limit(50)
                .toList();
    }

    private Map<String, Object> nestedMap(Map<String, Object> payload, String key) {
        Object value = payload == null ? null : payload.get(key);
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> result = new LinkedHashMap<>();
            map.forEach((mapKey, mapValue) -> {
                if (mapKey != null) {
                    result.put(mapKey.toString(), mapValue);
                }
            });
            return result;
        }
        return Map.of();
    }

    private String buildQuery(UUID modelVersionId, UUID projectId, String selectedMetricCode, String selectedSignalCode) {
        List<String> params = new ArrayList<>();
        addQueryParam(params, "modelVersionId", modelVersionId == null ? null : modelVersionId.toString());
        addQueryParam(params, "projectId", projectId == null ? null : projectId.toString());
        addQueryParam(params, "selectedMetricCode", selectedMetricCode);
        addQueryParam(params, "selectedSignalCode", selectedSignalCode);
        return params.isEmpty() ? "" : "&" + String.join("&", params);
    }

    private void addQueryParam(List<String> params, String key, String value) {
        if (hasText(value)) {
            params.add(key + "=" + value.trim());
        }
    }

    private Map<String, Object> safeMap(io.r2dbc.postgresql.codec.Json json) {
        try {
            return jsonService.toMap(json);
        } catch (RuntimeException ignored) {
            return Map.of();
        }
    }

    private Object valueFromMap(Object value, String key) {
        if (value instanceof Map<?, ?> map) {
            return map.get(key);
        }
        return null;
    }

    private String payloadPreview(Map<String, Object> payload) {
        if (payload == null || payload.isEmpty()) {
            return null;
        }
        String text = payload.toString();
        return text.length() > 220 ? text.substring(0, 217) + "..." : text;
    }

    private String provenanceSummary(Map<String, Object> provenance) {
        if (provenance == null || provenance.isEmpty()) {
            return null;
        }
        return firstNonBlank(
                textFrom(provenance, "source", "collectorType", "sourceObjectType"),
                payloadPreview(provenance)
        );
    }

    private String textFrom(Map<String, Object> payload, String... keys) {
        if (payload == null) {
            return null;
        }
        for (String key : keys) {
            Object value = payload.get(key);
            if (value != null && !value.toString().isBlank()) {
                return value.toString();
            }
        }
        return null;
    }

    private String text(Object value) {
        return value == null || value.toString().isBlank() ? null : value.toString();
    }

    private BigDecimal number(Object value) {
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue());
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return new BigDecimal(text.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private OffsetDateTime parseOffset(String value) {
        if (!hasText(value)) {
            return null;
        }
        try {
            return OffsetDateTime.parse(value);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private BigDecimal scoreRatio(BigDecimal value) {
        if (value == null) {
            return null;
        }
        if (value.compareTo(BigDecimal.ONE) > 0) {
            return value.divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP);
        }
        return value.setScale(6, RoundingMode.HALF_UP);
    }

    private BigDecimal percent(BigDecimal ratio) {
        return ratio == null ? null : ratio.multiply(BigDecimal.valueOf(100)).setScale(2, RoundingMode.HALF_UP);
    }

    private String formatContribution(BigDecimal contribution) {
        return contribution == null ? null : plain(percent(contribution)) + "%";
    }

    private String plain(BigDecimal value) {
        return value == null ? "-" : value.stripTrailingZeros().toPlainString();
    }

    private boolean booleanFrom(Map<String, Object> payload, String key) {
        Object value = payload == null ? null : payload.get(key);
        return Boolean.TRUE.equals(value) || value != null && "true".equalsIgnoreCase(value.toString());
    }

    private String displayRunId(UUID runId) {
        if (runId == null) {
            return null;
        }
        String value = runId.toString();
        return value.length() <= 12 ? value : value.substring(0, 8) + "..." + value.substring(value.length() - 4);
    }

    @SafeVarargs
    private <T> T firstNonNull(T... values) {
        for (T value : values) {
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (hasText(value)) {
                return value.trim();
            }
        }
        return null;
    }

    private void addIfPresent(Set<String> values, String value) {
        if (hasText(value)) {
            values.add(value.trim());
        }
    }

    private void putIfPresent(Map<String, Object> values, String key, Object value) {
        if (value != null) {
            values.put(key, value);
        }
    }

    private boolean containsIgnoreCase(String value, String needle) {
        return hasText(value) && hasText(needle) && value.toLowerCase(Locale.ROOT).contains(needle.toLowerCase(Locale.ROOT));
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private <T> List<T> safeList(List<T> values) {
        return values == null ? List.of() : values;
    }

    private static final class EvidenceLinks {
        private final LinkedHashSet<String> evidenceIds = new LinkedHashSet<>();
        private final LinkedHashSet<String> metricCodes = new LinkedHashSet<>();
        private final LinkedHashSet<String> signalCodes = new LinkedHashSet<>();
    }

    private static final class ReviewerSummary {
        private String decision;
        private BigDecimal score;
        private String comment;
        private List<String> flags = List.of();
        private String reviewerId;
        private OffsetDateTime reviewedAt;
        private String qualityStatus;
        private List<String> usedMetricCodes = List.of();
        private final Map<String, Object> provenance = new LinkedHashMap<>();

        private boolean hasInput() {
            return decision != null || score != null || comment != null || reviewerId != null;
        }

        private RunReviewDetailsResponse.ReviewerNotesDto toDto() {
            return RunReviewDetailsResponse.ReviewerNotesDto.builder()
                    .decision(decision)
                    .score(score)
                    .comment(comment)
                    .flags(flags)
                    .reviewerId(reviewerId)
                    .reviewedAt(reviewedAt)
                    .qualityStatus(qualityStatus)
                    .usedMetricCodes(usedMetricCodes)
                    .provenance(provenance)
                    .build();
        }
    }
}
