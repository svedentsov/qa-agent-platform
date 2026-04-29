package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.svedentsov.qa.agentops.api.dto.response.RunLineageResponse;
import com.svedentsov.qa.agentops.api.dto.response.SignalMetricMappingResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsEvidenceArtifact;
import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsRunLineageEvent;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsEvidenceArtifactRepository;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsRunLineageEventRepository;
import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsMetricResult;
import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsRunReadModelRepository;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoreVerdictThresholds;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import io.r2dbc.postgresql.codec.Json;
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
public class RunLineageService {

    private static final TypeReference<Map<String, BigDecimal>> GROUP_SCORE_MAP = new TypeReference<>() {
    };
    private static final TypeReference<List<ScoringSimulationResponse.HardGateResultDto>> HARD_GATE_LIST =
            new TypeReference<>() {
            };

    private final AgentOpsRunReadModelRepository runReadModelRepository;
    private final AgentOpsScorecardRepository scorecardRepository;
    private final AgentOpsMetricResultRepository metricResultRepository;
    private final AgentOpsRunLineageEventRepository lineageEventRepository;
    private final AgentOpsEvidenceArtifactRepository evidenceArtifactRepository;
    private final AgentOpsEvaluationModelVersionRepository modelVersionRepository;
    private final ScoreVerdictThresholdService thresholdService;
    private final SignalMetricMappingService signalMetricMappingService;
    private final AgentOpsJsonService jsonService;

    public Mono<RunLineageResponse> getRunLineage(
            UUID runId,
            UUID modelVersionId,
            UUID projectId,
            String selectedSignalCode,
            String selectedMetricCode
    ) {
        if (runId == null) {
            return Mono.error(new IllegalArgumentException("runId is required"));
        }

        Mono<Optional<AgentRunReadModel>> runMono = runReadModelRepository.findRunById(runId, projectId)
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty());
        Mono<Optional<AgentOpsScorecard>> scorecardMono = scorecardRepository.findLatestByRunId(runId)
                .filter(scorecard -> modelVersionId == null || modelVersionId.equals(scorecard.getModelVersionId()))
                .filter(scorecard -> projectId == null || projectId.equals(scorecard.getProjectId()))
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty());

        return Mono.zip(runMono, scorecardMono)
                .flatMap(tuple -> {
                    Optional<AgentRunReadModel> run = tuple.getT1();
                    Optional<AgentOpsScorecard> scorecard = tuple.getT2();
                    UUID resolvedModelVersionId = modelVersionId != null
                            ? modelVersionId
                            : scorecard.map(AgentOpsScorecard::getModelVersionId).orElse(null);
                    Mono<List<AgentOpsMetricResult>> metricResultsMono = scorecard
                            .map(value -> metricResultRepository.findByScorecardId(value.getId()).collectList())
                            .orElseGet(() -> Mono.just(List.of()));
                    Mono<List<AgentOpsRunLineageEvent>> eventsMono = scorecard
                            .map(value -> lineageEventRepository.findByScorecardIdOrderByEventTimeAsc(value.getId()).collectList())
                            .orElseGet(() -> lineageEventRepository.findByRunIdOrderByEventTimeAsc(runId).collectList());
                    Mono<List<AgentOpsEvidenceArtifact>> artifactsMono = evidenceArtifactRepository
                            .findByRunIdOrderByCreatedAtAsc(runId)
                            .collectList();
                    Mono<ScoreVerdictThresholds> thresholdsMono = resolveThresholds(resolvedModelVersionId);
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
                    ).onErrorReturn(emptyMappings());

                    return Mono.zip(metricResultsMono, eventsMono, artifactsMono, thresholdsMono, mappingsMono)
                            .map(data -> buildResponse(
                                    runId,
                                    run,
                                    scorecard,
                                    data.getT1(),
                                    data.getT2(),
                                    data.getT3(),
                                    data.getT4(),
                                    data.getT5(),
                                    selectedSignalCode,
                                    selectedMetricCode
                            ));
                });
    }

    private Mono<ScoreVerdictThresholds> resolveThresholds(UUID modelVersionId) {
        if (modelVersionId == null) {
            return Mono.just(thresholdService.resolve(null));
        }
        return modelVersionRepository.findById(modelVersionId)
                .map(version -> thresholdService.resolve(version.getVerdictThresholds()))
                .defaultIfEmpty(thresholdService.resolve(null));
    }

    private RunLineageResponse buildResponse(
            UUID runId,
            Optional<AgentRunReadModel> run,
            Optional<AgentOpsScorecard> scorecard,
            List<AgentOpsMetricResult> metricResults,
            List<AgentOpsRunLineageEvent> persistedEvents,
            List<AgentOpsEvidenceArtifact> persistedArtifacts,
            ScoreVerdictThresholds thresholds,
            SignalMetricMappingResponse mappings,
            String selectedSignalCode,
            String selectedMetricCode
    ) {
        Map<String, SignalMetricMappingResponse.SignalMetricMappingRowDto> mappingsByMetric = mappingsByMetric(mappings);
        Map<String, AgentOpsMetricResult> resultsByMetric = metricResults.stream()
                .filter(result -> result.getMetricCode() != null)
                .collect(Collectors.toMap(
                        result -> normalize(result.getMetricCode()),
                        Function.identity(),
                        (left, right) -> left,
                        LinkedHashMap::new
                ));
        Map<UUID, AgentOpsEvidenceArtifact> artifactsById = persistedArtifacts.stream()
                .filter(artifact -> artifact.getId() != null)
                .collect(Collectors.toMap(AgentOpsEvidenceArtifact::getId, Function.identity(), (left, right) -> left, LinkedHashMap::new));

        List<RunLineageResponse.EvidenceArtifactDto> persistedArtifactDtos = persistedArtifacts.stream()
                .map(this::mapArtifact)
                .toList();
        List<RunLineageResponse.LineageEventRowDto> eventRows = persistedEvents == null || persistedEvents.isEmpty()
                ? reconstructedRows(metricResults, persistedArtifactDtos, mappingsByMetric)
                : persistedRows(persistedEvents, resultsByMetric, artifactsById, mappingsByMetric);
        List<RunLineageResponse.EvidenceArtifactDto> relatedArtifacts = List.copyOf(persistedArtifactDtos);

        RunLineageResponse.LineageSummaryDto summary = buildSummary(scorecard, eventRows, relatedArtifacts.size());
        RunLineageResponse.RunHeaderDto header = buildHeader(runId, run, scorecard);
        RunLineageResponse.ScoreExplanationDto explanation = buildScoreExplanation(scorecard, metricResults, thresholds);
        RunLineageResponse.SelectedSignalLineageDto selectedSignal = buildSelectedSignal(
                eventRows,
                relatedArtifacts,
                selectedSignalCode,
                selectedMetricCode,
                scorecard.map(AgentOpsScorecard::getVerdict).orElse(null),
                scorecard.map(AgentOpsScorecard::getTotalScore).orElse(null)
        );

        return RunLineageResponse.builder()
                .runHeader(header)
                .pipelineStages(buildPipelineStages(summary))
                .legend(buildLegend())
                .eventRows(eventRows)
                .summary(summary)
                .scoreExplanation(explanation)
                .selectedSignal(selectedSignal)
                .relatedArtifacts(relatedArtifacts)
                .build();
    }

    private RunLineageResponse.RunHeaderDto buildHeader(
            UUID runId,
            Optional<AgentRunReadModel> run,
            Optional<AgentOpsScorecard> scorecard
    ) {
        AgentRunReadModel runModel = run.orElse(null);
        AgentOpsScorecard scorecardModel = scorecard.orElse(null);
        BigDecimal totalScore = scorecard.map(AgentOpsScorecard::getTotalScore).orElse(null);
        return RunLineageResponse.RunHeaderDto.builder()
                .runId(runId)
                .scorecardId(scorecard.map(AgentOpsScorecard::getId).orElse(null))
                .modelVersionId(scorecard.map(AgentOpsScorecard::getModelVersionId).orElse(null))
                .projectId(scorecard.map(AgentOpsScorecard::getProjectId).orElse(null))
                .status(runModel == null ? "unknown" : runModel.status())
                .startedAt(runModel == null ? null : runModel.startedAt())
                .durationMs(runModel == null ? null : runModel.durationMs())
                .agentName(firstNonBlank(scorecardModel == null ? null : scorecardModel.getAgentName(), runModel == null ? null : runModel.agentName()))
                .agentLevel(firstNonBlank(scorecardModel == null ? null : scorecardModel.getAgentLevel(), runModel == null ? null : runModel.agentLevel()))
                .scenario(runModel == null ? null : scenario(runModel))
                .modelName(runModel == null ? null : runModel.modelName())
                .costUsd(runModel == null || runModel.costUsd() == null ? null : BigDecimal.valueOf(runModel.costUsd()))
                .totalTokens(runModel == null ? null : runModel.totalTokens())
                .totalScore(totalScore)
                .totalScoreRatio(scoreRatio(totalScore))
                .verdict(scorecard.map(AgentOpsScorecard::getVerdict).orElse(runModel == null ? null : runModel.verdict()))
                .calculatedAt(scorecard.map(AgentOpsScorecard::getCalculatedAt).orElse(null))
                .build();
    }

    private String scenario(AgentRunReadModel run) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.putAll(safeMap(run.inputPayload()));
        payload.putAll(safeMap(run.outputResult()));
        return firstText(payload,
                "scenario",
                "scenarioName",
                "scenario_name",
                "scenarioCode",
                "scenario_code",
                "По умолчанию");
    }

    private List<RunLineageResponse.LineageEventRowDto> persistedRows(
            List<AgentOpsRunLineageEvent> events,
            Map<String, AgentOpsMetricResult> resultsByMetric,
            Map<UUID, AgentOpsEvidenceArtifact> artifactsById,
            Map<String, SignalMetricMappingResponse.SignalMetricMappingRowDto> mappingsByMetric
    ) {
        List<RunLineageResponse.LineageEventRowDto> rows = new ArrayList<>();
        int index = 1;
        for (AgentOpsRunLineageEvent event : events) {
            AgentOpsMetricResult metricResult = event.getMetricCode() == null
                    ? null
                    : resultsByMetric.get(normalize(event.getMetricCode()));
            AgentOpsEvidenceArtifact artifact = event.getEvidenceArtifactId() == null
                    ? null
                    : artifactsById.get(event.getEvidenceArtifactId());
            SignalMetricMappingResponse.SignalMetricMappingRowDto mapping = event.getMetricCode() == null
                    ? null
                    : mappingsByMetric.get(normalize(event.getMetricCode()));
            Map<String, Object> payload = safeMap(event.getPayload());
            rows.add(RunLineageResponse.LineageEventRowDto.builder()
                    .index(index++)
                    .eventId(event.getId())
                    .eventTime(event.getEventTime())
                    .eventType(event.getEventType())
                    .eventStatus(event.getEventStatus())
                    .rawSignalCode(event.getRawSignalCode())
                    .rawValue(rawValue(event.getRawValue()))
                    .transformationRule(event.getTransformationRule())
                    .derivedSignalCode(event.getDerivedSignalCode())
                    .derivedValue(event.getDerivedValue())
                    .metricCode(event.getMetricCode())
                    .metricName(metricResult == null ? metricName(mapping) : metricResult.getMetricName())
                    .groupCode(metricResult == null ? groupCode(mapping) : metricResult.getGroupCode())
                    .groupName(metricResult == null ? groupName(mapping) : metricResult.getGroupName())
                    .metricImpact(event.getMetricImpact())
                    .weightImpact(event.getWeightImpact())
                    .verdictImpact(event.getVerdictImpact())
                    .evidenceObjectId(event.getEvidenceArtifactId())
                    .evidenceObjectLabel(artifact == null ? evidenceLabel(payload) : artifact.getName())
                    .payload(payload)
                    .build());
        }
        return rows;
    }

    private List<RunLineageResponse.LineageEventRowDto> reconstructedRows(
            List<AgentOpsMetricResult> metricResults,
            List<RunLineageResponse.EvidenceArtifactDto> artifacts,
            Map<String, SignalMetricMappingResponse.SignalMetricMappingRowDto> mappingsByMetric
    ) {
        Map<String, RunLineageResponse.EvidenceArtifactDto> artifactByMetric = artifacts.stream()
                .filter(artifact -> artifact.metadata() != null && artifact.metadata().get("metricCode") != null)
                .collect(Collectors.toMap(
                        artifact -> normalize(artifact.metadata().get("metricCode").toString()),
                        Function.identity(),
                        (left, right) -> left,
                        LinkedHashMap::new
                ));
        List<RunLineageResponse.LineageEventRowDto> rows = new ArrayList<>();
        int index = 1;
        for (AgentOpsMetricResult result : metricResults.stream()
                .sorted(Comparator.comparing(AgentOpsMetricResult::getCalculatedAt, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(AgentOpsMetricResult::getMetricCode, Comparator.nullsLast(String::compareToIgnoreCase)))
                .toList()) {
            Map<String, Object> provenance = safeMap(result.getProvenance());
            SignalMetricMappingResponse.SignalMetricMappingRowDto mapping = result.getMetricCode() == null
                    ? null
                    : mappingsByMetric.get(normalize(result.getMetricCode()));
            RunLineageResponse.EvidenceArtifactDto artifact = result.getMetricCode() == null
                    ? null
                    : artifactByMetric.get(normalize(result.getMetricCode()));
            rows.add(RunLineageResponse.LineageEventRowDto.builder()
                    .index(index++)
                    .eventId(null)
                    .eventTime(result.getCalculatedAt())
                    .eventType(firstText(provenance, "eventType", "sourceObjectType", "collectorType", result.getCollectorType()))
                    .eventStatus(statusOrInfo(result.getStatus()))
                    .rawSignalCode(firstNonBlank(
                            firstText(provenance, "rawSignalCode", "sourceSignalCode", "signalCode", null),
                            rawSignalCode(mapping)
                    ))
                    .rawValue(firstObject(provenance, result.getRawValue(), "rawValue", "signalValue", "value", "sourceValue"))
                    .transformationRule(firstNonBlank(
                            firstText(provenance, "transformationRule", "expression", "formula", null),
                            transformationRule(mapping)
                    ))
                    .derivedSignalCode(firstNonBlank(
                            firstText(provenance, "derivedSignalCode", "metricCode", null, result.getMetricCode()),
                            derivedSignalCode(mapping)
                    ))
                    .derivedValue(result.getRawValue())
                    .metricCode(result.getMetricCode())
                    .metricName(firstNonBlank(result.getMetricName(), metricName(mapping)))
                    .groupCode(firstNonBlank(result.getGroupCode(), groupCode(mapping)))
                    .groupName(firstNonBlank(result.getGroupName(), groupName(mapping)))
                    .metricImpact(result.getContribution())
                    .weightImpact(result.getWeightPercent())
                    .verdictImpact(verdictImpact(result))
                    .evidenceObjectId(artifact == null ? null : artifact.id())
                    .evidenceObjectLabel(artifact == null ? evidenceLabel(provenance) : artifact.name())
                    .payload(provenance)
                    .build());
        }
        return rows;
    }

    private RunLineageResponse.LineageSummaryDto buildSummary(
            Optional<AgentOpsScorecard> scorecard,
            List<RunLineageResponse.LineageEventRowDto> rows,
            int artifactCount
    ) {
        int rawSignals = uniqueCount(rows.stream().map(RunLineageResponse.LineageEventRowDto::rawSignalCode).toList());
        int derivedSignals = uniqueCount(rows.stream().map(RunLineageResponse.LineageEventRowDto::derivedSignalCode).toList());
        int metrics = uniqueCount(rows.stream().map(RunLineageResponse.LineageEventRowDto::metricCode).toList());
        int groups = uniqueCount(rows.stream().map(RunLineageResponse.LineageEventRowDto::groupCode).toList());
        BigDecimal totalScore = scorecard.map(AgentOpsScorecard::getTotalScore).orElse(null);
        return RunLineageResponse.LineageSummaryDto.builder()
                .runEvents(rows.size())
                .rawSignals(rawSignals)
                .derivedSignals(derivedSignals)
                .metrics(metrics)
                .groups(groups)
                .artifacts(artifactCount)
                .finalScore(totalScore)
                .finalScoreRatio(scoreRatio(totalScore))
                .verdict(scorecard.map(AgentOpsScorecard::getVerdict).orElse(null))
                .build();
    }

    private SignalMetricMappingResponse emptyMappings() {
        return SignalMetricMappingResponse.builder()
                .items(List.of())
                .filters(null)
                .selectedChain(null)
                .pageMeta(null)
                .summary(null)
                .build();
    }

    private Map<String, SignalMetricMappingResponse.SignalMetricMappingRowDto> mappingsByMetric(
            SignalMetricMappingResponse mappings
    ) {
        if (mappings == null || mappings.items() == null) {
            return Map.of();
        }
        return mappings.items().stream()
                .filter(mapping -> mapping.finalMetric() != null && mapping.finalMetric().code() != null)
                .collect(Collectors.toMap(
                        mapping -> normalize(mapping.finalMetric().code()),
                        Function.identity(),
                        (left, right) -> left,
                        LinkedHashMap::new
                ));
    }

    private String rawSignalCode(SignalMetricMappingResponse.SignalMetricMappingRowDto mapping) {
        if (mapping == null || mapping.rawSignals() == null || mapping.rawSignals().isEmpty()) {
            return null;
        }
        return mapping.rawSignals().stream()
                .map(SignalMetricMappingResponse.SignalNodeDto::code)
                .filter(value -> value != null && !value.isBlank())
                .findFirst()
                .orElse(null);
    }

    private String derivedSignalCode(SignalMetricMappingResponse.SignalMetricMappingRowDto mapping) {
        return mapping == null || mapping.derivedSignal() == null ? null : mapping.derivedSignal().code();
    }

    private String transformationRule(SignalMetricMappingResponse.SignalMetricMappingRowDto mapping) {
        if (mapping == null) {
            return null;
        }
        if (mapping.transformation() != null) {
            return firstNonBlank(mapping.transformation().label(), mapping.transformation().operator());
        }
        return mapping.formula();
    }

    private String metricName(SignalMetricMappingResponse.SignalMetricMappingRowDto mapping) {
        return mapping == null || mapping.finalMetric() == null ? null : mapping.finalMetric().name();
    }

    private String groupCode(SignalMetricMappingResponse.SignalMetricMappingRowDto mapping) {
        return mapping == null || mapping.metricGroup() == null ? null : mapping.metricGroup().code();
    }

    private String groupName(SignalMetricMappingResponse.SignalMetricMappingRowDto mapping) {
        return mapping == null || mapping.metricGroup() == null ? null : mapping.metricGroup().name();
    }

    private List<RunLineageResponse.PipelineStageDto> buildPipelineStages(RunLineageResponse.LineageSummaryDto summary) {
        return List.of(
                stage("run_event", "Событие запуска", "События запуска", summary.runEvents(), null, null, "event"),
                stage("raw_signal", "Исходный сигнал", "Извлеченные исходные сигналы", summary.rawSignals(), null, null, "raw"),
                stage("derived_signal", "Производный сигнал", "Производные сигналы и правила", summary.derivedSignals(), null, null, "derived"),
                stage("metric_score", "Оценка метрики", "Метрики и нормализация", summary.metrics(), null, null, "metric"),
                stage("group_score", "Оценка группы", "Группы метрик", summary.groups(), null, null, "group"),
                stage("final_score", "Итоговая оценка", "Итоговая оценка", null, summary.finalScoreRatio(), null, "score"),
                stage("verdict", "Вердикт", "Финальный вердикт", null, null, summary.verdict(), verdictTone(summary.verdict()))
        );
    }

    private RunLineageResponse.PipelineStageDto stage(
            String code,
            String label,
            String description,
            Integer count,
            BigDecimal score,
            String verdict,
            String tone
    ) {
        return RunLineageResponse.PipelineStageDto.builder()
                .code(code)
                .label(label)
                .description(description)
                .count(count)
                .score(score)
                .verdict(verdict)
                .tone(tone)
                .build();
    }

    private List<RunLineageResponse.LegendItemDto> buildLegend() {
        return List.of(
                legend("run_event", "События", "#2563eb", "События выполнения агента"),
                legend("raw_signal", "Сырые сигналы", "#60a5fa", "Сигналы, извлеченные из запуска"),
                legend("derived_signal", "Производные сигналы", "#8b5cf6", "Значения после преобразований"),
                legend("metric", "Метрики", "#f59e0b", "Метрики оценки качества"),
                legend("group", "Группы", "#0f766e", "Группы метрик"),
                legend("score", "Итоговая оценка", "#22c55e", "Суммарная оценка"),
                legend("verdict", "Вердикт", "#15803d", "Финальное решение")
        );
    }

    private RunLineageResponse.LegendItemDto legend(String code, String label, String color, String description) {
        return RunLineageResponse.LegendItemDto.builder()
                .code(code)
                .label(label)
                .color(color)
                .description(description)
                .build();
    }

    private RunLineageResponse.ScoreExplanationDto buildScoreExplanation(
            Optional<AgentOpsScorecard> scorecard,
            List<AgentOpsMetricResult> metricResults,
            ScoreVerdictThresholds thresholds
    ) {
        BigDecimal totalScore = scorecard.map(AgentOpsScorecard::getTotalScore).orElse(null);
        List<ScoringSimulationResponse.HardGateResultDto> hardGates = scorecard
                .map(value -> jsonService.read(value.getHardGateResults(), HARD_GATE_LIST, List.<ScoringSimulationResponse.HardGateResultDto>of()))
                .orElse(List.of());
        int hardGateTotal = hardGates.size();
        int hardGatePassed = (int) hardGates.stream().filter(ScoringSimulationResponse.HardGateResultDto::passed).count();

        return RunLineageResponse.ScoreExplanationDto.builder()
                .totalScore(totalScore)
                .totalScoreRatio(scoreRatio(totalScore))
                .scoreScale("0-100")
                .verdict(scorecard.map(AgentOpsScorecard::getVerdict).orElse(null))
                .thresholds(RunLineageResponse.ThresholdsDto.builder()
                        .pass(thresholds.passThreshold())
                        .warn(thresholds.warnThreshold())
                        .fail(thresholds.failThreshold())
                        .build())
                .topPositiveDrivers(topPositive(metricResults))
                .topNegativeDrivers(topNegative(metricResults))
                .groupBreakdown(groupBreakdown(scorecard, metricResults))
                .hardGatesPassed(hardGatePassed)
                .hardGatesTotal(hardGateTotal)
                .explanation(explanationText(scorecard.map(AgentOpsScorecard::getVerdict).orElse(null), totalScore, thresholds, hardGatePassed, hardGateTotal))
                .build();
    }

    private List<RunLineageResponse.ContributionDto> topPositive(List<AgentOpsMetricResult> metricResults) {
        return metricResults.stream()
                .filter(result -> valueOrZero(result.getContribution()).compareTo(BigDecimal.ZERO) > 0)
                .sorted(Comparator.comparing((AgentOpsMetricResult result) -> valueOrZero(result.getContribution())).reversed())
                .limit(5)
                .map(result -> contribution(result, contributionLoss(result)))
                .toList();
    }

    private List<RunLineageResponse.ContributionDto> topNegative(List<AgentOpsMetricResult> metricResults) {
        return metricResults.stream()
                .filter(result -> contributionLoss(result).compareTo(BigDecimal.ZERO) > 0 || isRiskStatus(result.getStatus()))
                .sorted(Comparator.comparing((AgentOpsMetricResult result) -> contributionLoss(result)).reversed())
                .limit(5)
                .map(result -> contribution(result, contributionLoss(result)))
                .toList();
    }

    private RunLineageResponse.ContributionDto contribution(AgentOpsMetricResult result, BigDecimal loss) {
        return RunLineageResponse.ContributionDto.builder()
                .metricCode(result.getMetricCode())
                .metricName(result.getMetricName())
                .groupCode(result.getGroupCode())
                .groupName(result.getGroupName())
                .contribution(result.getContribution())
                .contributionLoss(loss)
                .status(result.getStatus())
                .build();
    }

    private List<RunLineageResponse.GroupBreakdownDto> groupBreakdown(
            Optional<AgentOpsScorecard> scorecard,
            List<AgentOpsMetricResult> metricResults
    ) {
        Map<String, BigDecimal> persistedGroups = scorecard
                .map(value -> jsonService.read(value.getGroupScores(), GROUP_SCORE_MAP, Map.<String, BigDecimal>of()))
                .orElse(Map.of());
        if (!persistedGroups.isEmpty()) {
            return persistedGroups.entrySet().stream()
                    .map(entry -> RunLineageResponse.GroupBreakdownDto.builder()
                            .groupCode(entry.getKey())
                            .groupName(groupName(metricResults, entry.getKey()))
                            .contribution(entry.getValue())
                            .normalizedScore(null)
                            .status(groupStatus(metricResults, entry.getKey()))
                            .build())
                    .toList();
        }
        return metricResults.stream()
                .collect(Collectors.groupingBy(
                        result -> display(result.getGroupCode()),
                        LinkedHashMap::new,
                        Collectors.toList()
                ))
                .entrySet()
                .stream()
                .map(entry -> RunLineageResponse.GroupBreakdownDto.builder()
                        .groupCode(entry.getKey())
                        .groupName(groupName(entry.getValue(), entry.getKey()))
                        .contribution(entry.getValue().stream()
                                .map(AgentOpsMetricResult::getContribution)
                                .map(this::valueOrZero)
                                .reduce(BigDecimal.ZERO, BigDecimal::add))
                        .normalizedScore(averageNormalized(entry.getValue()))
                        .status(groupStatus(entry.getValue()))
                        .build())
                .toList();
    }

    private RunLineageResponse.SelectedSignalLineageDto buildSelectedSignal(
            List<RunLineageResponse.LineageEventRowDto> eventRows,
            List<RunLineageResponse.EvidenceArtifactDto> artifacts,
            String selectedSignalCode,
            String selectedMetricCode,
            String verdict,
            BigDecimal finalScore
    ) {
        RunLineageResponse.LineageEventRowDto selected = selectRow(eventRows, selectedSignalCode, selectedMetricCode);
        if (selected == null) {
            return RunLineageResponse.SelectedSignalLineageDto.builder()
                    .selectedCode(null)
                    .selectedType(null)
                    .label("Нет выбранного сигнала")
                    .value(null)
                    .contribution(null)
                    .status("NO_DATA")
                    .chain(List.of())
                    .artifacts(List.of())
                    .details(Map.of())
                    .build();
        }
        List<RunLineageResponse.EvidenceArtifactDto> selectedArtifacts = artifacts.stream()
                .filter(artifact -> selected.evidenceObjectId() != null && selected.evidenceObjectId().equals(artifact.id())
                        || artifact.metadata() != null && selected.metricCode() != null
                        && selected.metricCode().equalsIgnoreCase(String.valueOf(artifact.metadata().get("metricCode"))))
                .toList();
        String requestedSignalType = signalTypeFor(selected, selectedSignalCode);
        boolean requestedMetricMatches = selectedMetricCode != null
                && !selectedMetricCode.isBlank()
                && normalize(selectedMetricCode).equals(normalize(selected.metricCode()));
        String selectedCode = firstNonBlank(
                requestedSignalType == null ? null : selectedSignalCode,
                requestedMetricMatches ? selectedMetricCode : null,
                selected.derivedSignalCode(),
                selected.rawSignalCode(),
                selected.metricCode()
        );
        String selectedType = firstNonBlank(
                requestedSignalType,
                requestedMetricMatches ? "metric" : null,
                selectedType(selected)
        );
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("metricCode", selected.metricCode());
        details.put("metricName", selected.metricName());
        details.put("groupCode", selected.groupCode());
        details.put("groupName", selected.groupName());
        details.put("eventType", selected.eventType());
        details.put("finalScore", finalScore);
        details.put("verdict", verdict);

        return RunLineageResponse.SelectedSignalLineageDto.builder()
                .selectedCode(selectedCode)
                .selectedType(selectedType)
                .label(selected.metricName() == null ? selectedCode : selected.metricName())
                .value(selected.derivedValue())
                .contribution(selected.metricImpact())
                .status(selected.eventStatus())
                .chain(chain(selected, verdict, finalScore))
                .artifacts(selectedArtifacts)
                .details(details)
                .build();
    }

    private RunLineageResponse.LineageEventRowDto selectRow(
            List<RunLineageResponse.LineageEventRowDto> rows,
            String selectedSignalCode,
            String selectedMetricCode
    ) {
        if (selectedSignalCode != null && !selectedSignalCode.isBlank()) {
            String normalized = normalize(selectedSignalCode);
            Optional<RunLineageResponse.LineageEventRowDto> row = rows.stream()
                    .filter(item -> normalized.equals(normalize(item.rawSignalCode()))
                            || normalized.equals(normalize(item.derivedSignalCode())))
                    .findFirst();
            if (row.isPresent()) {
                return row.get();
            }
        }
        if (selectedMetricCode != null && !selectedMetricCode.isBlank()) {
            String normalized = normalize(selectedMetricCode);
            Optional<RunLineageResponse.LineageEventRowDto> row = rows.stream()
                    .filter(item -> normalized.equals(normalize(item.metricCode())))
                    .findFirst();
            if (row.isPresent()) {
                return row.get();
            }
        }
        return rows.isEmpty() ? null : rows.get(0);
    }

    private List<RunLineageResponse.ChainStepDto> chain(
            RunLineageResponse.LineageEventRowDto row,
            String verdict,
            BigDecimal finalScore
    ) {
        List<RunLineageResponse.ChainStepDto> steps = new ArrayList<>();
        steps.add(chainStep("run_event", row.eventType(), "Событие запуска", null, row.eventStatus(), metadata("eventTime", row.eventTime())));
        if (row.rawSignalCode() != null) {
            steps.add(chainStep("raw_signal", row.rawSignalCode(), "Исходный сигнал", null, row.eventStatus(), metadata("rawValue", row.rawValue())));
        }
        if (row.transformationRule() != null) {
            steps.add(chainStep("transformation_rule", row.transformationRule(), "Правило преобразования", null, row.eventStatus(), Map.of()));
        }
        if (row.derivedSignalCode() != null) {
            steps.add(chainStep("derived_signal", row.derivedSignalCode(), "Производный сигнал", row.derivedValue(), row.eventStatus(), Map.of()));
        }
        if (row.metricCode() != null) {
            steps.add(chainStep("metric", row.metricCode(), display(row.metricName()), row.metricImpact(), row.eventStatus(), metadata("weightImpact", row.weightImpact())));
        }
        if (row.groupCode() != null) {
            steps.add(chainStep("group", row.groupCode(), display(row.groupName()), null, row.eventStatus(), Map.of()));
        }
        steps.add(chainStep("final_score", "final_score", "Итоговая оценка", scoreRatio(finalScore), verdict, metadata("score", finalScore)));
        steps.add(chainStep("verdict", verdict, "Вердикт", null, verdict, Map.of()));
        return steps;
    }

    private RunLineageResponse.ChainStepDto chainStep(
            String type,
            String code,
            String label,
            BigDecimal value,
            String status,
            Map<String, Object> metadata
    ) {
        return RunLineageResponse.ChainStepDto.builder()
                .type(type)
                .code(code)
                .label(label)
                .value(value)
                .status(status)
                .metadata(metadata)
                .build();
    }

    private Map<String, Object> metadata(String key, Object value) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put(key, value);
        return metadata;
    }

    private RunLineageResponse.EvidenceArtifactDto mapArtifact(AgentOpsEvidenceArtifact artifact) {
        return RunLineageResponse.EvidenceArtifactDto.builder()
                .id(artifact.getId())
                .runId(artifact.getRunId())
                .artifactType(artifact.getArtifactType())
                .name(artifact.getName())
                .uri(artifact.getUri())
                .contentHash(artifact.getContentHash())
                .metadata(safeMap(artifact.getMetadata()))
                .createdAt(artifact.getCreatedAt())
                .build();
    }

    private String explanationText(
            String verdict,
            BigDecimal totalScore,
            ScoreVerdictThresholds thresholds,
            int hardGatePassed,
            int hardGateTotal
    ) {
        if (totalScore == null) {
            return "Оценочная карта для запуска пока не рассчитана.";
        }
        if (hardGateTotal > 0 && hardGatePassed < hardGateTotal) {
            return "Вердикт ограничен обязательным правилом качества: часть обязательных проверок не пройдена.";
        }
        String normalizedVerdict = verdict == null ? "" : verdict.toUpperCase(Locale.ROOT);
        if ("PASS".equals(normalizedVerdict) || "pass".equalsIgnoreCase(verdict)) {
            return "Итоговая оценка достигла порога прохождения " + thresholds.passThreshold() + ".";
        }
        if ("WARN".equals(normalizedVerdict) || "warn".equalsIgnoreCase(verdict)) {
            return "Итоговая оценка ниже порога прохождения, но выше порога предупреждения.";
        }
        return "Итоговая оценка ниже допустимого порога или заблокирована качественными правилами.";
    }

    private String groupName(List<AgentOpsMetricResult> metricResults, String groupCode) {
        return metricResults.stream()
                .filter(result -> Objects.equals(display(result.getGroupCode()), display(groupCode)))
                .map(AgentOpsMetricResult::getGroupName)
                .filter(value -> value != null && !value.isBlank())
                .findFirst()
                .orElse(groupCode);
    }

    private String groupStatus(List<AgentOpsMetricResult> results) {
        if (results.stream().anyMatch(result -> isRiskStatus(result.getStatus()) && statusOrInfo(result.getStatus()).contains("fail"))) {
            return "FAIL";
        }
        if (results.stream().anyMatch(result -> statusOrInfo(result.getStatus()).contains("warn"))) {
            return "WARN";
        }
        if (results.stream().anyMatch(result -> statusOrInfo(result.getStatus()).contains("no_data"))) {
            return "NO_DATA";
        }
        return results.isEmpty() ? "NO_DATA" : "PASS";
    }

    private String groupStatus(List<AgentOpsMetricResult> metricResults, String groupCode) {
        return groupStatus(metricResults.stream()
                .filter(result -> Objects.equals(display(result.getGroupCode()), display(groupCode)))
                .toList());
    }

    private BigDecimal averageNormalized(List<AgentOpsMetricResult> results) {
        List<BigDecimal> values = results.stream()
                .map(AgentOpsMetricResult::getNormalizedScore)
                .filter(Objects::nonNull)
                .toList();
        if (values.isEmpty()) {
            return null;
        }
        return values.stream()
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .divide(BigDecimal.valueOf(values.size()), 6, RoundingMode.HALF_UP);
    }

    private BigDecimal verdictImpact(AgentOpsMetricResult result) {
        BigDecimal contribution = valueOrZero(result.getContribution());
        if (isRiskStatus(result.getStatus())) {
            return contribution.subtract(contributionLoss(result));
        }
        return contribution;
    }

    private BigDecimal contributionLoss(AgentOpsMetricResult result) {
        BigDecimal maxContribution = result.getWeightPercent() == null ? BigDecimal.ZERO : result.getWeightPercent();
        BigDecimal contribution = valueOrZero(result.getContribution());
        if (maxContribution.compareTo(BigDecimal.ONE) > 0) {
            maxContribution = maxContribution.divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP);
        }
        BigDecimal loss = maxContribution.subtract(contribution);
        return loss.compareTo(BigDecimal.ZERO) < 0 ? BigDecimal.ZERO : loss;
    }

    private Object rawValue(Json rawValue) {
        Map<String, Object> payload = safeMap(rawValue);
        if (payload.containsKey("value")) {
            return payload.get("value");
        }
        return payload;
    }

    private Object firstObject(Map<String, Object> values, Object fallback, String... keys) {
        Object value = firstObject(values, keys);
        return value == null ? fallback : value;
    }

    private Object firstObject(Map<String, Object> values, String... keys) {
        if (values == null || keys == null) {
            return null;
        }
        for (String key : keys) {
            if (key != null && values.containsKey(key) && values.get(key) != null) {
                return values.get(key);
            }
        }
        return null;
    }

    private String firstText(Map<String, Object> values, String key1, String key2, String key3, String fallback) {
        Object value = firstObject(values, key1, key2, key3);
        if (value == null || value.toString().isBlank()) {
            return fallback;
        }
        return value.toString();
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
        Object value = firstObject(values, key1, key2, key3, key4, key5);
        if (value == null || value.toString().isBlank()) {
            return fallback;
        }
        return value.toString();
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

    private Map<String, Object> safeMap(Json json) {
        try {
            return jsonService.toMap(json);
        } catch (RuntimeException ignored) {
            return Map.of();
        }
    }

    private BigDecimal scoreRatio(BigDecimal score) {
        if (score == null) {
            return null;
        }
        BigDecimal value = score.compareTo(BigDecimal.ONE) > 0
                ? score.divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP)
                : score;
        return value.setScale(6, RoundingMode.HALF_UP);
    }

    private int uniqueCount(List<String> values) {
        Set<String> unique = values.stream()
                .filter(value -> value != null && !value.isBlank())
                .map(this::normalize)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        return unique.size();
    }

    private boolean isRiskStatus(String status) {
        String normalized = statusOrInfo(status);
        return normalized.contains("fail") || normalized.contains("warn") || normalized.contains("no_data");
    }

    private String statusOrInfo(String status) {
        return status == null || status.isBlank() ? "info" : status.trim().toLowerCase(Locale.ROOT);
    }

    private String verdictTone(String verdict) {
        String normalized = statusOrInfo(verdict);
        if (normalized.contains("pass")) {
            return "success";
        }
        if (normalized.contains("warn")) {
            return "warning";
        }
        if (normalized.contains("fail") || normalized.contains("block")) {
            return "danger";
        }
        return "neutral";
    }

    private String selectedType(RunLineageResponse.LineageEventRowDto row) {
        if (row.derivedSignalCode() != null && !row.derivedSignalCode().isBlank()) {
            return "derived_signal";
        }
        if (row.rawSignalCode() != null && !row.rawSignalCode().isBlank()) {
            return "raw_signal";
        }
        return "metric";
    }

    private String signalTypeFor(RunLineageResponse.LineageEventRowDto row, String selectedSignalCode) {
        String normalized = normalize(selectedSignalCode);
        if (normalized.equals(normalize(row.derivedSignalCode()))) {
            return "derived_signal";
        }
        if (normalized.equals(normalize(row.rawSignalCode()))) {
            return "raw_signal";
        }
        return null;
    }

    private String evidenceLabel(Map<String, Object> payload) {
        return firstText(payload, "evidenceObjectId", "sourceObjectId", "sourceMetricResultId", null);
    }

    private String display(String value) {
        return value == null || value.isBlank() ? "unknown" : value;
    }

    private BigDecimal valueOrZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }
}
