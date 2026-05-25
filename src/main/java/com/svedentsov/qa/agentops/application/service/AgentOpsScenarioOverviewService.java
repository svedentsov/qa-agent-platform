package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agent.registry.AgentRegistryService;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioBuilderOverviewResponse;
import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsMetricResult;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import com.svedentsov.qa.agentops.domain.runinspector.entity.AgentOpsRunTraceEvent;
import com.svedentsov.qa.agentops.domain.runinspector.repository.AgentOpsRunTraceEventRepository;
import com.svedentsov.qa.agentops.domain.scenariobuilder.entity.AgentOpsScenarioDraft;
import com.svedentsov.qa.agentops.domain.scenariobuilder.repository.AgentOpsScenarioDraftRepository;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsEvaluationRun;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsEvaluationRunScenario;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsEvaluationRunRepository;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsEvaluationRunScenarioRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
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
public class AgentOpsScenarioOverviewService {

    private static final BigDecimal ONE = BigDecimal.ONE;
    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);
    private static final DateTimeFormatter SERIES_LABEL_FORMAT = DateTimeFormatter.ofPattern("dd.MM HH:mm");

    private final AgentRegistryService agentRegistryService;
    private final AgentOpsScenarioDraftRepository draftRepository;
    private final AgentOpsEvaluationRunRepository runRepository;
    private final AgentOpsEvaluationRunScenarioRepository runScenarioRepository;
    private final AgentOpsScorecardRepository scorecardRepository;
    private final AgentOpsMetricResultRepository metricResultRepository;
    private final AgentOpsRunTraceEventRepository traceEventRepository;
    private final AgentOpsJsonService jsonService;

    public Mono<ScenarioBuilderOverviewResponse> getDraftOverview(UUID draftId) {
        if (draftId == null) {
            return Mono.error(new IllegalArgumentException("Scenario draft id is required."));
        }
        return draftRepository.findById(draftId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Scenario draft not found: " + draftId)))
                .flatMap(draft -> runRepository.findLatestByScenarioBuilderDraftId(draftId)
                        .map(Optional::of)
                        .defaultIfEmpty(Optional.empty())
                        .flatMap(run -> buildOverview(draft, run.orElse(null))));
    }

    public Mono<ScenarioBuilderOverviewResponse> getRunOverview(UUID runId) {
        if (runId == null) {
            return Mono.error(new IllegalArgumentException("Scenario run id is required."));
        }
        return runRepository.findById(runId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Scenario run not found: " + runId)))
                .flatMap(run -> {
                    Mono<AgentOpsScenarioDraft> draftMono = run.getScenarioBuilderDraftId() == null
                            ? Mono.empty()
                            : draftRepository.findById(run.getScenarioBuilderDraftId());
                    return draftMono
                            .map(Optional::of)
                            .defaultIfEmpty(Optional.empty())
                            .flatMap(draft -> buildOverview(draft.orElse(null), run));
                });
    }

    private Mono<ScenarioBuilderOverviewResponse> buildOverview(AgentOpsScenarioDraft draft, AgentOpsEvaluationRun run) {
        UUID runId = run == null ? null : run.getId();
        Mono<Optional<AgentOpsScorecard>> scorecardMono = runId == null
                ? Mono.just(Optional.empty())
                : scorecardRepository.findLatestByRunId(runId).map(Optional::of).defaultIfEmpty(Optional.empty());
        Mono<List<AgentOpsEvaluationRunScenario>> scenariosMono = runId == null
                ? Mono.just(List.of())
                : runScenarioRepository.findByRunId(runId).collectList();
        Mono<List<AgentOpsRunTraceEvent>> eventsMono = runId == null
                ? Mono.just(List.of())
                : traceEventRepository.findByRunIdOrderByOffsetMsAscStartedAtAsc(runId).collectList();

        return Mono.zip(scorecardMono, scenariosMono, eventsMono)
                .flatMap(tuple -> {
                    Optional<AgentOpsScorecard> scorecard = tuple.getT1();
                    Mono<List<AgentOpsMetricResult>> metricsMono = scorecard
                            .map(value -> metricResultRepository.findByScorecardId(value.getId()).collectList())
                            .orElseGet(() -> Mono.just(List.of()));
                    Mono<Optional<AgentOpsScorecard>> baselineMono = resolveBaseline(draft);
                    return Mono.zip(metricsMono, baselineMono)
                            .flatMap(nested -> {
                                List<AgentOpsMetricResult> currentMetrics = nested.getT1();
                                Optional<AgentOpsScorecard> baseline = nested.getT2();
                                Mono<List<AgentOpsMetricResult>> baselineMetricsMono = baseline
                                        .map(value -> metricResultRepository.findByScorecardId(value.getId()).collectList())
                                        .orElseGet(() -> Mono.just(List.of()));
                                Mono<List<AgentOpsScorecard>> historyMono = comparableHistory(scorecard.orElse(null));
                                Mono<List<AgentOpsEvaluationRun>> runHistoryMono = runHistory(draft, run);
                                return Mono.zip(baselineMetricsMono, historyMono, runHistoryMono).map(historyTuple -> buildResponse(
                                        draft,
                                        run,
                                        scorecard.orElse(null),
                                        currentMetrics,
                                        tuple.getT2(),
                                        tuple.getT3(),
                                        baseline.orElse(null),
                                        historyTuple.getT1(),
                                        historyTuple.getT2(),
                                        historyTuple.getT3()
                                ));
                            });
                });
    }

    private Mono<List<AgentOpsEvaluationRun>> runHistory(AgentOpsScenarioDraft draft, AgentOpsEvaluationRun current) {
        UUID draftId = draft == null ? current == null ? null : current.getScenarioBuilderDraftId() : draft.getId();
        if (draftId == null) {
            return current == null ? Mono.just(List.of()) : Mono.just(List.of(current));
        }
        return runRepository.findRecentByScenarioBuilderDraftId(draftId, 5)
                .collectList()
                .map(runs -> {
                    if (runs.isEmpty() && current != null) {
                        return List.of(current);
                    }
                    return runs;
                });
    }

    private Mono<List<AgentOpsScorecard>> comparableHistory(AgentOpsScorecard current) {
        if (current == null) {
            return Mono.just(List.of());
        }
        return scorecardRepository.findRecentComparable(
                        current.getProjectId(),
                        current.getModelVersionId(),
                        current.getAgentName(),
                        current.getId(),
                        7
                )
                .collectList();
    }

    private Mono<Optional<AgentOpsScorecard>> resolveBaseline(AgentOpsScenarioDraft draft) {
        if (draft == null || !draft.isCompareWithBaseline() || draft.getBaselineId() == null) {
            return Mono.just(Optional.empty());
        }
        UUID baselineId = draft.getBaselineId();
        Mono<AgentOpsScorecard> byScorecardId = scorecardRepository.findById(baselineId);
        Mono<AgentOpsScorecard> byRunId = Mono.defer(() -> runRepository.findById(baselineId)
                .flatMap(run -> scorecardRepository.findLatestByRunId(run.getId())));
        return byScorecardId.switchIfEmpty(byRunId)
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty());
    }

    private ScenarioBuilderOverviewResponse buildResponse(
            AgentOpsScenarioDraft draft,
            AgentOpsEvaluationRun run,
            AgentOpsScorecard scorecard,
            List<AgentOpsMetricResult> currentMetrics,
            List<AgentOpsEvaluationRunScenario> runScenarios,
            List<AgentOpsRunTraceEvent> traceEvents,
            AgentOpsScorecard baseline,
            List<AgentOpsMetricResult> baselineMetrics,
            List<AgentOpsScorecard> historyScorecards,
            List<AgentOpsEvaluationRun> runHistory
    ) {
        ScenarioBuilderOverviewResponse.ScoreSummaryDto scoreSummary = scoreSummary(draft, run, scorecard, runScenarios);
        ScenarioBuilderOverviewResponse.BaselineComparisonDto baselineComparison = baselineComparison(draft, scorecard, currentMetrics, baseline, baselineMetrics, historyScorecards);
        ScenarioBuilderOverviewResponse.ReadinessDto readiness = readiness(draft, run, scoreSummary, baselineComparison);
        List<ScenarioBuilderOverviewResponse.RiskDto> risks = risks(draft, scoreSummary, baselineComparison, readiness, traceEvents);
        ScenarioBuilderOverviewResponse.QualityGateExplanationDto qualityGate = qualityGate(scoreSummary, baselineComparison, readiness, risks);

        return ScenarioBuilderOverviewResponse.builder()
                .draftId(draft == null ? null : draft.getId())
                .runId(run == null ? null : run.getId())
                .scoreSummary(scoreSummary)
                .usage(usage(traceEvents))
                .timing(timing(run, traceEvents))
                .baselineComparison(baselineComparison)
                .criteria(criteria(draft, currentMetrics))
                .qualityGate(qualityGate)
                .risks(risks)
                .readiness(readiness)
                .runHistory(runHistory(runHistory))
                .generatedAt(OffsetDateTime.now(ZoneOffset.UTC))
                .build();
    }

    private ScenarioBuilderOverviewResponse.ScoreSummaryDto scoreSummary(
            AgentOpsScenarioDraft draft,
            AgentOpsEvaluationRun run,
            AgentOpsScorecard scorecard,
            List<AgentOpsEvaluationRunScenario> runScenarios
    ) {
        BigDecimal rawScore = firstNonNull(
                scorecard == null ? null : scorecard.getTotalScore(),
                run == null ? null : run.getTotalScore()
        );
        BigDecimal score = normalizeScore(rawScore);
        BigDecimal thresholdPercent = normalizeThresholdPercent(draft == null ? null : draft.getQualityThreshold());
        BigDecimal threshold = normalizeScore(thresholdPercent);
        int total = runScenarios == null ? 0 : runScenarios.size();
        int failed = runScenarios == null ? 0 : (int) runScenarios.stream().filter(this::failedScenario).count();
        int passed = Math.max(0, total - failed);
        BigDecimal passRate = total == 0 ? null : BigDecimal.valueOf(passed)
                .divide(BigDecimal.valueOf(total), 4, RoundingMode.HALF_UP)
                .stripTrailingZeros();

        return ScenarioBuilderOverviewResponse.ScoreSummaryDto.builder()
                .score(score)
                .maxScore(ONE.setScale(2, RoundingMode.HALF_UP))
                .threshold(threshold)
                .thresholdPercent(thresholdPercent)
                .status(scoreStatus(score, threshold, run))
                .passedCount(total == 0 ? null : passed)
                .failedCount(total == 0 ? null : failed)
                .totalCount(total == 0 ? null : total)
                .passRate(passRate)
                .build();
    }

    private ScenarioBuilderOverviewResponse.UsageDto usage(List<AgentOpsRunTraceEvent> traceEvents) {
        List<AgentOpsRunTraceEvent> events = safeList(traceEvents);
        long inputTokens = events.stream()
                .map(AgentOpsRunTraceEvent::getInputTokens)
                .filter(Objects::nonNull)
                .mapToLong(Integer::longValue)
                .sum();
        long outputTokens = events.stream()
                .map(AgentOpsRunTraceEvent::getOutputTokens)
                .filter(Objects::nonNull)
                .mapToLong(Integer::longValue)
                .sum();
        BigDecimal cost = events.stream()
                .map(AgentOpsRunTraceEvent::getCostUsd)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(4, RoundingMode.HALF_UP)
                .stripTrailingZeros();
        return ScenarioBuilderOverviewResponse.UsageDto.builder()
                .inputTokens(inputTokens)
                .outputTokens(outputTokens)
                .totalTokens(inputTokens + outputTokens)
                .costUsd(cost)
                .build();
    }

    private ScenarioBuilderOverviewResponse.TimingDto timing(AgentOpsEvaluationRun run, List<AgentOpsRunTraceEvent> traceEvents) {
        List<Long> durations = safeList(traceEvents).stream()
                .map(AgentOpsRunTraceEvent::getDurationMs)
                .filter(Objects::nonNull)
                .filter(value -> value >= 0)
                .toList();
        BigDecimal averageSeconds = durations.isEmpty()
                ? null
                : BigDecimal.valueOf(durations.stream().mapToLong(Long::longValue).average().orElse(0) / 1_000.0)
                .setScale(2, RoundingMode.HALF_UP)
                .stripTrailingZeros();
        BigDecimal totalSeconds = totalDurationSeconds(run, durations);
        return ScenarioBuilderOverviewResponse.TimingDto.builder()
                .averageDurationSeconds(averageSeconds)
                .totalDurationSeconds(totalSeconds)
                .startedAt(run == null ? null : run.getStartedAt())
                .completedAt(run == null ? null : run.getCompletedAt())
                .build();
    }

    private BigDecimal totalDurationSeconds(AgentOpsEvaluationRun run, List<Long> durations) {
        if (run != null && run.getStartedAt() != null && run.getCompletedAt() != null) {
            return BigDecimal.valueOf(Duration.between(run.getStartedAt(), run.getCompletedAt()).toMillis() / 1_000.0)
                    .setScale(2, RoundingMode.HALF_UP)
                    .stripTrailingZeros();
        }
        long totalMs = durations == null ? 0 : durations.stream().mapToLong(Long::longValue).sum();
        return totalMs == 0
                ? null
                : BigDecimal.valueOf(totalMs / 1_000.0).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros();
    }

    private ScenarioBuilderOverviewResponse.BaselineComparisonDto baselineComparison(
            AgentOpsScenarioDraft draft,
            AgentOpsScorecard current,
            List<AgentOpsMetricResult> currentMetrics,
            AgentOpsScorecard baseline,
            List<AgentOpsMetricResult> baselineMetrics,
            List<AgentOpsScorecard> historyScorecards
    ) {
        boolean enabled = draft != null && draft.isCompareWithBaseline();
        BigDecimal currentScore = normalizeScore(current == null ? null : current.getTotalScore());
        BigDecimal baselineScore = normalizeScore(baseline == null ? null : baseline.getTotalScore());
        BigDecimal deltaPercent = scoreDeltaPercent(currentScore, baselineScore);
        return ScenarioBuilderOverviewResponse.BaselineComparisonDto.builder()
                .enabled(enabled)
                .baselineFound(baseline != null)
                .baselineId(draft == null ? null : draft.getBaselineId())
                .baselineLabel(baselineLabel(baseline, draft))
                .currentScore(currentScore)
                .baselineScore(baselineScore)
                .deltaPercent(deltaPercent)
                .status(baselineStatus(enabled, baseline, deltaPercent))
                .metricDeltas(metricDeltas(currentMetrics, baselineMetrics))
                .series(series(current, historyScorecards, baselineScore))
                .build();
    }

    private List<ScenarioBuilderOverviewResponse.MetricDeltaDto> metricDeltas(
            List<AgentOpsMetricResult> currentMetrics,
            List<AgentOpsMetricResult> baselineMetrics
    ) {
        Map<String, AgentOpsMetricResult> baselineByCode = safeList(baselineMetrics).stream()
                .filter(item -> hasText(item.getMetricCode()))
                .collect(Collectors.toMap(
                        item -> normalizeCode(item.getMetricCode()),
                        Function.identity(),
                        (left, right) -> left,
                        LinkedHashMap::new
                ));
        return safeList(currentMetrics).stream()
                .filter(item -> hasText(item.getMetricCode()))
                .map(current -> {
                    AgentOpsMetricResult baseline = baselineByCode.get(normalizeCode(current.getMetricCode()));
                    BigDecimal currentScore = normalizeScore(firstNonNull(current.getNormalizedScore(), current.getRawValue()));
                    BigDecimal baselineScore = baseline == null ? null : normalizeScore(firstNonNull(baseline.getNormalizedScore(), baseline.getRawValue()));
                    BigDecimal delta = currentScore == null || baselineScore == null ? null : currentScore.subtract(baselineScore).setScale(4, RoundingMode.HALF_UP).stripTrailingZeros();
                    return ScenarioBuilderOverviewResponse.MetricDeltaDto.builder()
                            .metricCode(current.getMetricCode())
                            .metricName(firstNonBlank(current.getMetricName(), current.getMetricCode()))
                            .currentScore(currentScore)
                            .baselineScore(baselineScore)
                            .delta(delta)
                            .status(deltaStatus(delta))
                            .build();
                })
                .toList();
    }

    private List<ScenarioBuilderOverviewResponse.SeriesPointDto> series(
            AgentOpsScorecard current,
            List<AgentOpsScorecard> historyScorecards,
            BigDecimal baselineScore
    ) {
        List<AgentOpsScorecard> points = new ArrayList<>();
        points.addAll(safeList(historyScorecards));
        points.sort(Comparator.comparing(
                scorecard -> firstNonNull(scorecard.getCalculatedAt(), scorecard.getPeriodEnd(), scorecard.getPeriodStart()),
                Comparator.nullsLast(Comparator.naturalOrder())
        ));
        if (current != null) {
            points.removeIf(item -> item.getId() != null && item.getId().equals(current.getId()));
            points.add(current);
        }
        if (points.isEmpty() && baselineScore == null) {
            return List.of();
        }
        Set<String> labels = new HashSet<>();
        return points.stream()
                .map(scorecard -> ScenarioBuilderOverviewResponse.SeriesPointDto.builder()
                        .label(uniqueSeriesLabel(seriesLabel(scorecard), labels))
                        .current(normalizeScore(scorecard.getTotalScore()))
                        .baseline(baselineScore)
                        .build())
                .toList();
    }

    private String seriesLabel(AgentOpsScorecard scorecard) {
        OffsetDateTime at = firstNonNull(scorecard.getCalculatedAt(), scorecard.getPeriodEnd(), scorecard.getPeriodStart());
        if (at != null) {
            return SERIES_LABEL_FORMAT.format(at);
        }
        if (scorecard.getRunId() != null) {
            return scorecard.getRunId().toString().substring(0, 8);
        }
        return scorecard.getId() == null ? "scorecard" : scorecard.getId().toString().substring(0, 8);
    }

    private String uniqueSeriesLabel(String baseLabel, Set<String> labels) {
        String label = firstNonBlank(baseLabel, "scorecard");
        if (labels.add(label)) {
            return label;
        }
        int suffix = 2;
        while (!labels.add(label + " #" + suffix)) {
            suffix++;
        }
        return label + " #" + suffix;
    }

    @SuppressWarnings("unchecked")
    private List<ScenarioBuilderOverviewResponse.CriteriaScoreDto> criteria(
            AgentOpsScenarioDraft draft,
            List<AgentOpsMetricResult> currentMetrics
    ) {
        BigDecimal threshold = normalizeScore(normalizeThresholdPercent(draft == null ? null : draft.getQualityThreshold()));
        Map<String, AgentOpsMetricResult> metricByCode = safeList(currentMetrics).stream()
                .filter(item -> hasText(item.getMetricCode()))
                .collect(Collectors.toMap(
                        item -> normalizeCode(item.getMetricCode()),
                        Function.identity(),
                        (left, right) -> left,
                        LinkedHashMap::new
                ));
        List<Map<String, Object>> configured = configuredCriteria(draft);
        if (configured.isEmpty()) {
            return safeList(currentMetrics).stream()
                    .sorted(Comparator.comparing(AgentOpsMetricResult::getMetricCode, Comparator.nullsLast(String::compareToIgnoreCase)))
                    .limit(8)
                    .map(metric -> criteriaRow(
                            metric.getMetricCode(),
                            metric.getMetricName(),
                            null,
                            metric.getMetricCode(),
                            metric.getWeightPercent(),
                            null,
                            null,
                            metric,
                            threshold
                    ))
                    .toList();
        }
        return configured.stream()
                .map(item -> {
                    String code = text(item, "code", "metricCode", "id");
                    String name = firstNonBlank(text(item, "name", "label", "title"), code);
                    String description = text(item, "description", "helpText", "hint");
                    String metricCode = firstNonBlank(text(item, "metricCode", "metric", "signalCode"), code);
                    BigDecimal weight = number(firstObject(item, "weight", "weightPercent"));
                    BigDecimal criterionThreshold = normalizeOptionalScore(number(firstObject(item, "threshold", "minScore", "target")));
                    Boolean required = bool(firstObject(item, "required", "mandatory"));
                    AgentOpsMetricResult metric = metricCode == null ? null : metricByCode.get(normalizeCode(metricCode));
                    return criteriaRow(code, name, description, metricCode, weight, criterionThreshold, required, metric, threshold);
                })
                .toList();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> configuredCriteria(AgentOpsScenarioDraft draft) {
        if (draft == null || draft.getPipelineConfig() == null) {
            return List.of();
        }
        Map<String, Object> config = jsonService.toMap(draft.getPipelineConfig());
        Object criteria = config.get("criteria");
        if (criteria instanceof List<?> list) {
            return list.stream()
                    .filter(Map.class::isInstance)
                    .map(item -> (Map<String, Object>) item)
                    .toList();
        }
        return List.of();
    }

    private ScenarioBuilderOverviewResponse.CriteriaScoreDto criteriaRow(
            String code,
            String name,
            String description,
            String metricCode,
            BigDecimal weight,
            BigDecimal criterionThreshold,
            Boolean required,
            AgentOpsMetricResult metric,
            BigDecimal threshold
    ) {
        BigDecimal score = metric == null ? null : normalizeScore(firstNonNull(metric.getNormalizedScore(), metric.getRawValue()));
        BigDecimal effectiveThreshold = criterionThreshold == null ? threshold : criterionThreshold;
        String status = metric == null ? "no_data" : metricStatus(metric, score, effectiveThreshold);
        return ScenarioBuilderOverviewResponse.CriteriaScoreDto.builder()
                .code(code)
                .name(firstNonBlank(name, code, "criterion"))
                .description(description)
                .metricCode(metricCode)
                .weight(normalizeWeight(weight))
                .threshold(effectiveThreshold)
                .score(score)
                .status(status)
                .required(required)
                .explanation(criteriaExplanation(metricCode, score, effectiveThreshold, status))
                .build();
    }

    private ScenarioBuilderOverviewResponse.ReadinessDto readiness(
            AgentOpsScenarioDraft draft,
            AgentOpsEvaluationRun run,
            ScenarioBuilderOverviewResponse.ScoreSummaryDto score,
            ScenarioBuilderOverviewResponse.BaselineComparisonDto baseline
    ) {
        List<ScenarioBuilderOverviewResponse.ReadinessCheckDto> checks = new ArrayList<>();
        checks.add(check("required_params", "Все обязательные параметры заполнены", requiredParamsReady(draft) ? "passed" : "failed",
                requiredParamsReady(draft) ? null : "Заполните название, цель, агента, модель, тип проверки и датасет."));
        checks.add(check("agent_registered", "Агент зарегистрирован", agentReady(draft) ? "passed" : "failed",
                agentReady(draft) ? null : "Выбранный агент не найден в реестре выполнения."));
        checks.add(check("quality_threshold", "Порог качества настроен", score.threshold() == null ? "failed" : "passed",
                score.threshold() == null ? "Укажите порог качества." : null));
        checks.add(check("baseline", "Эталон проверен", baselineReady(baseline) ? "passed" : "warning",
                baselineReady(baseline) ? null : "Сравнение включено, но эталон не найден."));
        checks.add(check("run_status", "Последний запуск проверен", runReady(run) ? "passed" : "warning",
                runReady(run) ? null : "Для сценария еще нет завершенного запуска."));

        List<String> blocking = checks.stream()
                .filter(item -> "failed".equalsIgnoreCase(item.status()))
                .map(ScenarioBuilderOverviewResponse.ReadinessCheckDto::message)
                .filter(this::hasText)
                .toList();
        List<String> warnings = checks.stream()
                .filter(item -> "warning".equalsIgnoreCase(item.status()))
                .map(ScenarioBuilderOverviewResponse.ReadinessCheckDto::message)
                .filter(this::hasText)
                .toList();
        String status = !blocking.isEmpty() ? "BLOCKED" : warnings.isEmpty() ? "READY" : "READY_WITH_WARNINGS";
        return ScenarioBuilderOverviewResponse.ReadinessDto.builder()
                .status(status)
                .launchEnabled(blocking.isEmpty())
                .checks(checks)
                .blockingReasons(blocking)
                .warningReasons(warnings)
                .build();
    }

    private List<ScenarioBuilderOverviewResponse.RiskDto> risks(
            AgentOpsScenarioDraft draft,
            ScenarioBuilderOverviewResponse.ScoreSummaryDto score,
            ScenarioBuilderOverviewResponse.BaselineComparisonDto baseline,
            ScenarioBuilderOverviewResponse.ReadinessDto readiness,
            List<AgentOpsRunTraceEvent> traceEvents
    ) {
        List<ScenarioBuilderOverviewResponse.RiskDto> risks = new ArrayList<>();
        if (baseline.enabled() && !baseline.baselineFound()) {
            risks.add(risk("baseline-missing", "MEDIUM", "Эталон не выбран или не найден",
                    "Сравнение с эталоном включено, но подходящая базовая линия недоступна.", "OPEN_BASELINE_DETAILS", null));
        }
        if (score.score() != null && score.threshold() != null
                && score.score().subtract(score.threshold()).abs().compareTo(new BigDecimal("0.03")) <= 0) {
            risks.add(risk("quality-threshold-close-to-score", "MEDIUM", "Порог качества близок к текущему баллу",
                    "Небольшие колебания результата могут перевести сценарий в ошибку или предупреждение.", "OPEN_SCORE_DETAILS", null));
        }
        if (draft != null && isContractCheck(draft) && !hasText(draft.getExpectedJsonSchemaName()) && draft.getExpectedJsonSchemaArtifactId() == null) {
            risks.add(risk("schema-missing", "MEDIUM", "JSON-схема не выбрана",
                    "Контрактная проверка без схемы не сможет надежно проверить структуру ответа.", "OPEN_SCHEMA_EDITOR", null));
        }
        long failedSchemaValidations = schemaValidationCount(traceEvents, "failed");
        long warningSchemaValidations = schemaValidationCount(traceEvents, "warning");
        if (failedSchemaValidations > 0) {
            risks.add(risk("schema-validation-failed", "HIGH", "Ответ не соответствует JSON-схеме",
                    "Последний запуск содержит нарушения схемы: " + failedSchemaValidations + ".", "OPEN_SCHEMA_DETAILS", null));
        } else if (warningSchemaValidations > 0) {
            risks.add(risk("schema-validation-warning", "MEDIUM", "JSON-схема проверена частично",
                    "Схема выбрана, но ее содержимое недоступно или проверка завершилась предупреждением.", "OPEN_SCHEMA_DETAILS", null));
        }
        if (draft != null && draft.isSaveArtifacts() && containsSensitiveTraceHint(traceEvents)) {
            risks.add(risk("trace-retention-sensitive-data", "LOW", "Трассировка может содержать чувствительные данные",
                    "Проверьте срок хранения и маскирование данных для договоров и юридических текстов.", "OPEN_TRACE_SETTINGS", null));
        }
        if (!readiness.blockingReasons().isEmpty()) {
            risks.add(risk("readiness-blocked", "HIGH", "Сценарий заблокирован для запуска",
                    String.join(" ", readiness.blockingReasons()), "FIX_REQUIRED_FIELDS", null));
        }
        return risks;
    }

    private long schemaValidationCount(List<AgentOpsRunTraceEvent> traceEvents, String status) {
        return safeList(traceEvents).stream()
                .filter(event -> "response_validation".equalsIgnoreCase(event.getEventType()))
                .filter(event -> status.equalsIgnoreCase(firstNonBlank(event.getStatus(), "")))
                .count();
    }

    private boolean requiredParamsReady(AgentOpsScenarioDraft draft) {
        return draft != null
                && hasText(draft.getName())
                && hasText(draft.getGoal())
                && hasText(draft.getAgentId())
                && hasText(draft.getModelId())
                && hasText(draft.getCheckType())
                && (draft.getDatasetId() != null || hasText(draft.getPackageCode()));
    }

    private boolean agentReady(AgentOpsScenarioDraft draft) {
        return draft != null && hasText(draft.getAgentId()) && agentRegistryService.getAgent(draft.getAgentId()).isPresent();
    }

    private boolean baselineReady(ScenarioBuilderOverviewResponse.BaselineComparisonDto baseline) {
        return baseline == null || !baseline.enabled() || baseline.baselineFound();
    }

    private boolean runReady(AgentOpsEvaluationRun run) {
        return run != null && !"running".equalsIgnoreCase(firstNonBlank(run.getStatus(), ""));
    }

    private boolean failedScenario(AgentOpsEvaluationRunScenario scenario) {
        if (scenario == null) {
            return false;
        }
        String status = normalize(scenario.getStatus());
        String verdict = normalize(scenario.getVerdict());
        return status.contains("fail") || "fail".equals(verdict) || "failed".equals(verdict);
    }

    private String scoreStatus(BigDecimal score, BigDecimal threshold, AgentOpsEvaluationRun run) {
        if (run != null && "failed".equalsIgnoreCase(run.getStatus())) {
            return "failed";
        }
        if (score == null) {
            return "no_data";
        }
        if (threshold == null) {
            return "warning";
        }
        return score.compareTo(threshold) >= 0 ? "passed" : "failed";
    }

    private String baselineStatus(boolean enabled, AgentOpsScorecard baseline, BigDecimal deltaPercent) {
        if (!enabled) {
            return "disabled";
        }
        if (baseline == null) {
            return "missing";
        }
        if (deltaPercent == null || deltaPercent.compareTo(BigDecimal.ZERO) == 0) {
            return "stable";
        }
        return deltaPercent.compareTo(BigDecimal.ZERO) > 0 ? "improved" : "degraded";
    }

    private String deltaStatus(BigDecimal delta) {
        if (delta == null) {
            return "no_data";
        }
        if (delta.compareTo(BigDecimal.ZERO) == 0) {
            return "stable";
        }
        return delta.compareTo(BigDecimal.ZERO) > 0 ? "improved" : "degraded";
    }

    private String metricStatus(AgentOpsMetricResult metric, BigDecimal score, BigDecimal threshold) {
        if (hasText(metric.getStatus())) {
            return normalize(metric.getStatus());
        }
        if (score == null || threshold == null) {
            return "no_data";
        }
        return score.compareTo(threshold) >= 0 ? "passed" : "failed";
    }

    private String baselineLabel(AgentOpsScorecard baseline, AgentOpsScenarioDraft draft) {
        if (baseline != null) {
            if (baseline.getRunId() != null) {
                return "Эталонный запуск " + baseline.getRunId();
            }
            return "Эталонная оценка " + baseline.getId();
        }
        if (draft != null && draft.getBaselineId() != null) {
            return "Эталон " + draft.getBaselineId();
        }
        return null;
    }

    private ScenarioBuilderOverviewResponse.ReadinessCheckDto check(String code, String label, String status, String message) {
        return ScenarioBuilderOverviewResponse.ReadinessCheckDto.builder()
                .code(code)
                .label(label)
                .status(status)
                .message(message)
                .build();
    }

    private ScenarioBuilderOverviewResponse.RiskDto risk(
            String code,
            String severity,
            String title,
            String description,
            String actionCode,
            String actionUrl
    ) {
        return ScenarioBuilderOverviewResponse.RiskDto.builder()
                .code(code)
                .severity(severity)
                .title(title)
                .description(description)
                .actionCode(actionCode)
                .actionUrl(actionUrl)
                .build();
    }

    private ScenarioBuilderOverviewResponse.QualityGateExplanationDto qualityGate(
            ScenarioBuilderOverviewResponse.ScoreSummaryDto score,
            ScenarioBuilderOverviewResponse.BaselineComparisonDto baseline,
            ScenarioBuilderOverviewResponse.ReadinessDto readiness,
            List<ScenarioBuilderOverviewResponse.RiskDto> risks
    ) {
        List<String> reasons = new ArrayList<>();
        if (score.score() == null) {
            reasons.add("Нет завершенного результата для расчета quality gate.");
        } else if ("passed".equalsIgnoreCase(score.status())) {
            reasons.add("Текущий скор выше или равен порогу качества.");
        } else {
            reasons.add("Текущий скор ниже порога качества.");
        }
        reasons.addAll(safeList(readiness.blockingReasons()));
        reasons.addAll(safeList(readiness.warningReasons()));
        if (baseline != null && baseline.enabled()) {
            reasons.add(baseline.baselineFound()
                    ? "Сравнение с baseline выполнено."
                    : "Baseline включен, но эталонный прогон не найден.");
        }
        safeList(risks).stream()
                .filter(risk -> "HIGH".equalsIgnoreCase(risk.severity()))
                .map(ScenarioBuilderOverviewResponse.RiskDto::description)
                .filter(this::hasText)
                .forEach(reasons::add);

        List<String> actions = new ArrayList<>();
        if (!safeList(readiness.blockingReasons()).isEmpty()) {
            actions.add("Заполнить обязательные параметры сценария.");
        }
        if (score.score() != null && score.threshold() != null && score.score().compareTo(score.threshold()) < 0) {
            actions.add("Проверить проваленные критерии и скорректировать промпт, данные или порог.");
        }
        if (baseline != null && baseline.enabled() && !baseline.baselineFound()) {
            actions.add("Выбрать доступный baseline или отключить сравнение.");
        }
        if (actions.isEmpty()) {
            actions.add("Сценарий можно запускать повторно для подтверждения стабильности.");
        }

        String status = !safeList(readiness.blockingReasons()).isEmpty()
                ? "blocked"
                : firstNonBlank(score.status(), readiness.status(), "no_data");
        return ScenarioBuilderOverviewResponse.QualityGateExplanationDto.builder()
                .status(status)
                .title(qualityGateTitle(status))
                .summary(qualityGateSummary(score, readiness))
                .reasons(reasons.stream().distinct().toList())
                .nextActions(actions.stream().distinct().toList())
                .build();
    }

    private String qualityGateTitle(String status) {
        return switch (normalize(status)) {
            case "passed", "ready" -> "Quality Gate пройден";
            case "failed" -> "Quality Gate не пройден";
            case "blocked" -> "Запуск заблокирован";
            case "warning", "ready_with_warnings" -> "Quality Gate требует внимания";
            default -> "Quality Gate ожидает данных";
        };
    }

    private String qualityGateSummary(
            ScenarioBuilderOverviewResponse.ScoreSummaryDto score,
            ScenarioBuilderOverviewResponse.ReadinessDto readiness
    ) {
        if (!safeList(readiness.blockingReasons()).isEmpty()) {
            return "Есть блокирующие условия, которые нужно исправить до запуска.";
        }
        if (score.score() == null) {
            return "После первого прогона здесь появится итоговый вердикт и причины решения.";
        }
        return "Скор " + score.score() + " при пороге " + score.threshold() + ".";
    }

    private List<ScenarioBuilderOverviewResponse.RunHistoryDto> runHistory(List<AgentOpsEvaluationRun> runs) {
        return safeList(runs).stream()
                .map(run -> ScenarioBuilderOverviewResponse.RunHistoryDto.builder()
                        .runId(run.getId())
                        .status(run.getStatus())
                        .verdict(run.getVerdict())
                        .score(normalizeScore(run.getTotalScore()))
                        .startedAt(run.getStartedAt())
                        .completedAt(run.getCompletedAt())
                        .durationSeconds(runDuration(run))
                        .label(runLabel(run))
                        .build())
                .toList();
    }

    private BigDecimal runDuration(AgentOpsEvaluationRun run) {
        if (run == null || run.getStartedAt() == null || run.getCompletedAt() == null) {
            return null;
        }
        return BigDecimal.valueOf(Duration.between(run.getStartedAt(), run.getCompletedAt()).toMillis() / 1_000.0)
                .setScale(2, RoundingMode.HALF_UP)
                .stripTrailingZeros();
    }

    private String runLabel(AgentOpsEvaluationRun run) {
        if (run == null || run.getId() == null) {
            return "Прогон";
        }
        String date = run.getStartedAt() == null ? null : SERIES_LABEL_FORMAT.format(run.getStartedAt());
        return firstNonBlank(date, "Прогон") + " · " + run.getId().toString().substring(0, 8);
    }

    private String criteriaExplanation(String metricCode, BigDecimal score, BigDecimal threshold, String status) {
        if (score == null) {
            return "Для метрики " + firstNonBlank(metricCode, "criterion") + " пока нет данных.";
        }
        if (threshold == null) {
            return "Метрика " + firstNonBlank(metricCode, "criterion") + " получила скор " + score + ".";
        }
        String comparator = score.compareTo(threshold) >= 0 ? "не ниже" : "ниже";
        return "Метрика " + firstNonBlank(metricCode, "criterion") + " получила скор " + score
                + ", это " + comparator + " порога " + threshold + " (" + status + ").";
    }

    private boolean isContractCheck(AgentOpsScenarioDraft draft) {
        return draft != null && "contract".equalsIgnoreCase(firstNonBlank(draft.getCheckType(), ""));
    }

    private boolean containsSensitiveTraceHint(List<AgentOpsRunTraceEvent> traceEvents) {
        return safeList(traceEvents).stream()
                .map(AgentOpsRunTraceEvent::getPayload)
                .filter(Objects::nonNull)
                .map(jsonService::toMap)
                .map(Map::toString)
                .map(String::toLowerCase)
                .anyMatch(value -> value.contains("contract") || value.contains("договор") || value.contains("passport") || value.contains("inn"));
    }

    private BigDecimal normalizeThresholdPercent(BigDecimal value) {
        if (value == null) {
            return BigDecimal.valueOf(90).setScale(2, RoundingMode.HALF_UP);
        }
        BigDecimal normalized = value.compareTo(ONE) <= 0 ? value.multiply(ONE_HUNDRED) : value;
        return normalized.max(BigDecimal.ZERO).min(ONE_HUNDRED).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros();
    }

    private BigDecimal normalizeScore(BigDecimal value) {
        if (value == null) {
            return null;
        }
        BigDecimal normalized = value.compareTo(ONE) > 0 ? value.divide(ONE_HUNDRED, 6, RoundingMode.HALF_UP) : value;
        return normalized.max(BigDecimal.ZERO).min(ONE).setScale(4, RoundingMode.HALF_UP).stripTrailingZeros();
    }

    private BigDecimal normalizeOptionalScore(BigDecimal value) {
        return value == null ? null : normalizeScore(value);
    }

    private BigDecimal normalizeWeight(BigDecimal value) {
        if (value == null) {
            return null;
        }
        BigDecimal normalized = value.compareTo(ONE) > 0 ? value.divide(ONE_HUNDRED, 6, RoundingMode.HALF_UP) : value;
        return normalized.setScale(4, RoundingMode.HALF_UP).stripTrailingZeros();
    }

    private BigDecimal scoreDeltaPercent(BigDecimal current, BigDecimal baseline) {
        if (current == null || baseline == null || baseline.compareTo(BigDecimal.ZERO) == 0) {
            return null;
        }
        return current.subtract(baseline)
                .divide(baseline.abs(), 6, RoundingMode.HALF_UP)
                .multiply(ONE_HUNDRED)
                .setScale(2, RoundingMode.HALF_UP)
                .stripTrailingZeros();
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

    private Boolean bool(Object value) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value instanceof String text && !text.isBlank()) {
            return Boolean.parseBoolean(text.trim());
        }
        return null;
    }

    private Object firstObject(Map<String, Object> source, String... keys) {
        if (source == null || keys == null) {
            return null;
        }
        for (String key : keys) {
            Object value = source.get(key);
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private String text(Map<String, Object> source, String... keys) {
        Object value = firstObject(source, keys);
        return value == null || value.toString().isBlank() ? null : value.toString();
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
            if (hasText(value)) {
                return value.trim();
            }
        }
        return null;
    }

    private <T> List<T> safeList(List<T> values) {
        return values == null ? List.of() : values;
    }

    private boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private String normalizeCode(String value) {
        return normalize(value).replace('-', '_');
    }
}
