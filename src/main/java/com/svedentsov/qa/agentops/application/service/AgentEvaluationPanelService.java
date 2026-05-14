package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.svedentsov.qa.agent.registry.AgentRegistryService;
import com.svedentsov.qa.agent.registry.model.AgentDefinition;
import com.svedentsov.qa.agentops.api.dto.response.AgentEvaluationPanelResponse;
import com.svedentsov.qa.agentops.api.dto.response.AgentMetricsDashboardResponse;
import com.svedentsov.qa.agentops.api.dto.response.RecommendationResponse;
import com.svedentsov.qa.agentops.api.dto.response.RunInspectorResponse;
import com.svedentsov.qa.agentops.api.dto.response.RunLineageResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsMetricResult;
import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsRunReadModelRepository;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsEvaluationRunScenario;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsEvaluationRunScenarioRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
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
public class AgentEvaluationPanelService {

    private static final TypeReference<Map<String, BigDecimal>> GROUP_SCORE_MAP = new TypeReference<>() {
    };
    private static final TypeReference<List<ScoringSimulationResponse.MetricScoreDto>> METRIC_SCORE_LIST =
            new TypeReference<>() {
            };
    private static final TypeReference<List<ScoringSimulationResponse.HardGateResultDto>> HARD_GATE_LIST =
            new TypeReference<>() {
            };
    private static final TypeReference<Map<String, Object>> OBJECT_MAP = new TypeReference<>() {
    };
    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);

    private final RunInspectorService runInspectorService;
    private final RunLineageService runLineageService;
    private final AgentMetricsDashboardService metricsDashboardService;
    private final AgentOpsRecommendationService recommendationService;
    private final AgentRegistryService agentRegistryService;
    private final AgentOpsScorecardRepository scorecardRepository;
    private final AgentOpsMetricResultRepository metricResultRepository;
    private final AgentOpsRunReadModelRepository runReadModelRepository;
    private final AgentOpsEvaluationRunScenarioRepository scenarioRepository;
    private final AgentOpsJsonService jsonService;

    public Mono<AgentEvaluationPanelResponse> getPanel(
            UUID runId,
            UUID modelVersionId,
            UUID projectId,
            Instant start,
            Instant end,
            Instant compareStart,
            Instant compareEnd,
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
        Mono<Optional<AgentOpsScorecard>> scorecardMono = scorecardRepository.findLatestByRunId(runId)
                .filter(scorecard -> modelVersionId == null || modelVersionId.equals(scorecard.getModelVersionId()))
                .filter(scorecard -> projectId == null || projectId.equals(scorecard.getProjectId()))
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty());

        return Mono.zip(runMono, scorecardMono)
                .flatMap(tuple -> {
                    Optional<AgentRunReadModel> run = tuple.getT1();
                    Optional<AgentOpsScorecard> scorecard = tuple.getT2();
                    if (run.isEmpty() && scorecard.isEmpty()) {
                        return Mono.error(new IllegalArgumentException("Run not found: " + runId));
                    }

                    ResolvedContext context = resolveContext(
                            runId,
                            run,
                            scorecard,
                            modelVersionId,
                            projectId,
                            start,
                            end,
                            compareStart,
                            compareEnd
                    );

                    Mono<RunInspectorResponse> inspectorMono = runInspectorService.getRunInspector(
                                    runId,
                                    context.modelVersionId(),
                                    context.projectId(),
                            selectedSignalCode,
                            selectedMetricCode,
                            includeTracePayload
                            );
                    Mono<RunLineageResponse> lineageMono = runLineageService.getRunLineage(
                                    runId,
                                    context.modelVersionId(),
                                    context.projectId(),
                                    selectedSignalCode,
                                    selectedMetricCode
                            );
                    Mono<AgentMetricsDashboardResponse> dashboardMono = metricsDashboardService.getDashboard(
                                    context.projectId(),
                                    context.modelVersionId(),
                                    context.periodStart().toInstant(),
                                    context.periodEnd().toInstant(),
                                    context.compareStart().toInstant(),
                                    context.compareEnd().toInstant(),
                                    context.agentLevel(),
                                    null,
                                    context.agentName(),
                                    "lastRunAt",
                                    "desc",
                                    0,
                                    50
                            );
                    Mono<AgentMetricsDashboardResponse> catalogDashboardMono = metricsDashboardService.getDashboard(
                                    null,
                                    null,
                                    context.periodStart().toInstant(),
                                    context.periodEnd().toInstant(),
                                    context.compareStart().toInstant(),
                                    context.compareEnd().toInstant(),
                                    null,
                                    null,
                                    null,
                                    "lastRunAt",
                                    "desc",
                                    0,
                                    500
                            );
                    Mono<DashboardPair> dashboardPairMono = Mono.zip(dashboardMono, catalogDashboardMono)
                            .map(dashboards -> new DashboardPair(dashboards.getT1(), dashboards.getT2()));
                    Mono<List<AgentOpsMetricResult>> metricResultsMono = scorecard
                            .map(value -> metricResultRepository.findByScorecardId(value.getId()).collectList())
                            .orElseGet(() -> Mono.just(List.of()));
                    Mono<Optional<AgentOpsScorecard>> baselineMono = loadBaseline(context)
                            .map(Optional::of)
                            .defaultIfEmpty(Optional.empty());
                    Mono<List<AgentRunReadModel>> historyRunsMono = runReadModelRepository
                            .findRuns(context.periodStart().minusDays(30).toInstant(), context.periodEnd().toInstant(), context.projectId(), 200)
                            .filter(item -> sameAgent(item.agentName(), context.agentName()))
                            .take(10)
                            .collectList();
                    Mono<List<AgentOpsScorecard>> historyScorecardsMono = scorecardRepository
                            .findForTrend(
                                    context.projectId(),
                                    context.modelVersionId(),
                                    context.periodStart().minusDays(30),
                                    context.periodEnd(),
                                    500
                            )
                            .filter(item -> sameAgent(item.getAgentName(), context.agentName()))
                            .collectList();
                    Mono<HistoryBundle> historyMono = Mono.zip(historyRunsMono, historyScorecardsMono)
                            .map(history -> new HistoryBundle(history.getT1(), history.getT2()));
                    Mono<List<AgentOpsEvaluationRunScenario>> scenariosMono = scenarioRepository.findByRunId(runId)
                            .collectList();
                    Mono<List<RecommendationResponse>> recommendationsMono = recommendationService
                            .getRecommendations(context.projectId(), context.agentName(), null, 10)
                            .collectList();

                    return Mono.zip(
                                    inspectorMono,
                                    lineageMono,
                                    dashboardPairMono,
                                    metricResultsMono,
                                    baselineMono,
                                    historyMono,
                                    scenariosMono,
                                    recommendationsMono
                            )
                            .map(data -> buildResponse(
                                    context,
                                    run,
                                    scorecard,
                                    data.getT1(),
                                    data.getT2(),
                                    data.getT3().current(),
                                    data.getT3().catalog(),
                                    data.getT4(),
                                    data.getT5(),
                                    data.getT6(),
                                    data.getT7(),
                                    data.getT8(),
                                    selectedSignalCode,
                                    selectedMetricCode,
                                    includeTracePayload
                            ));
                });
    }

    private Mono<AgentOpsScorecard> loadBaseline(ResolvedContext context) {
        if (context.modelVersionId() == null) {
            return Mono.empty();
        }
        return scorecardRepository.findLatestForAgentLevel(
                context.modelVersionId(),
                context.projectId(),
                context.agentName(),
                context.agentLevel(),
                context.compareStart(),
                context.compareEnd()
        );
    }

    private AgentEvaluationPanelResponse buildResponse(
            ResolvedContext context,
            Optional<AgentRunReadModel> run,
            Optional<AgentOpsScorecard> scorecard,
            RunInspectorResponse inspector,
            RunLineageResponse lineage,
            AgentMetricsDashboardResponse dashboard,
            AgentMetricsDashboardResponse catalogDashboard,
            List<AgentOpsMetricResult> metricResults,
            Optional<AgentOpsScorecard> baseline,
            HistoryBundle history,
            List<AgentOpsEvaluationRunScenario> scenarios,
            List<RecommendationResponse> persistedRecommendations,
            String selectedSignalCode,
            String selectedMetricCode,
            boolean includeTracePayload
    ) {
        Map<String, BigDecimal> currentGroupScores = currentGroupScores(scorecard, inspector, metricResults);
        Map<String, BigDecimal> baselineGroupScores = baseline
                .map(value -> jsonService.read(value.getGroupScores(), GROUP_SCORE_MAP, Map.<String, BigDecimal>of()))
                .orElseGet(Map::of);
        List<ScoringSimulationResponse.MetricScoreDto> currentMetricScores = metricScores(scorecard);
        List<ScoringSimulationResponse.MetricScoreDto> baselineMetricScores = baseline.map(this::metricScores).orElseGet(List::of);
        List<ScoringSimulationResponse.HardGateResultDto> hardGates = hardGates(scorecard);
        RegressionOutcome regressionRisk = calculateRegressionRisk(
                scorecard.orElse(null),
                baseline.orElse(null),
                hardGates,
                inspector,
                dashboard
        );
        List<AgentEvaluationPanelResponse.KpiDto> kpis = buildKpis(
                context,
                scorecard,
                baseline,
                currentGroupScores,
                baselineGroupScores,
                scenarios,
                dashboard,
                regressionRisk
        );
        List<AgentEvaluationPanelResponse.QualityCheckRowDto> qualityChecks = buildQualityChecks(inspector, hardGates);
        List<AgentEvaluationPanelResponse.FailedAssertionDto> failedAssertions = buildFailedAssertions(
                inspector,
                hardGates,
                scenarios
        );
        AgentEvaluationPanelResponse.VerdictRailDto verdictRail = buildVerdictRail(
                context,
                scorecard,
                currentGroupScores,
                qualityChecks,
                failedAssertions,
                regressionRisk,
                currentMetricScores,
                metricResults
        );

        return AgentEvaluationPanelResponse.builder()
                .header(buildHeader(context, scorecard, inspector))
                .context(AgentEvaluationPanelResponse.ContextDto.builder()
                        .periodStart(context.periodStart())
                        .periodEnd(context.periodEnd())
                        .compareStart(context.compareStart())
                        .compareEnd(context.compareEnd())
                        .selectedSignalCode(selectedSignalCode)
                        .selectedMetricCode(selectedMetricCode)
                        .includeTracePayload(includeTracePayload)
                        .baselineFound(baseline.isPresent())
                        .dataQualityStatus(dataQualityStatus(inspector, dashboard))
                        .dataQualityWarnings(dataQualityWarnings(inspector, dashboard))
                        .build())
                .agentCatalog(buildAgentCatalog(context, catalogDashboard))
                .kpis(kpis)
                .secondaryMetrics(buildSecondaryMetrics(context, inspector, dashboard))
                .baselineComparison(buildBaselineComparison(
                        scorecard.orElse(null),
                        baseline.orElse(null),
                        currentGroupScores,
                        baselineGroupScores,
                        currentMetricScores,
                        baselineMetricScores,
                        regressionRisk
                ))
                .metricProfile(buildMetricProfile(currentGroupScores, baselineGroupScores))
                .trends(buildTrends(context, dashboard, history.runs()))
                .qualityChecks(qualityChecks)
                .trace(buildTrace(inspector, lineage))
                .dataTabs(buildDataTabs(run, inspector, metricResults, currentMetricScores))
                .artifacts(buildArtifacts(inspector, lineage))
                .runHistory(buildRunHistory(history.runs(), history.scorecards()))
                .failedAssertions(failedAssertions)
                .scenarioCoverage(buildScenarioCoverage(scenarios, currentGroupScores))
                .recommendations(buildRecommendations(inspector, persistedRecommendations))
                .relatedEntities(buildRelatedEntities(run, inspector, lineage))
                .verdictRail(verdictRail)
                .pageMeta(AgentEvaluationPanelResponse.PageMetaDto.builder()
                        .generatedAt(OffsetDateTime.now(ZoneOffset.UTC))
                        .kpiCount(kpis.size())
                        .checkCount(qualityChecks.size())
                        .failedAssertionCount(failedAssertions.size())
                        .artifactCount(buildArtifacts(inspector, lineage).size())
                        .runHistoryCount(history.runs().size())
                        .build())
                .build();
    }

    private AgentEvaluationPanelResponse.HeaderDto buildHeader(
            ResolvedContext context,
            Optional<AgentOpsScorecard> scorecard,
            RunInspectorResponse inspector
    ) {
        RunInspectorResponse.RunHeaderDto header = inspector == null ? null : inspector.runHeader();
        return AgentEvaluationPanelResponse.HeaderDto.builder()
                .runId(context.runId())
                .scorecardId(scorecard.map(AgentOpsScorecard::getId).orElse(header == null ? null : header.scorecardId()))
                .modelVersionId(context.modelVersionId())
                .projectId(context.projectId())
                .agentName(context.agentName())
                .agentLevel(context.agentLevel())
                .scenario(header == null ? null : header.scenario())
                .modelName(header == null ? null : header.modelName())
                .environment(header == null ? null : header.environment())
                .status(header == null ? context.status() : header.status())
                .verdict(scorecard.map(AgentOpsScorecard::getVerdict).orElse(header == null ? context.verdict() : header.verdict()))
                .startedAt(header == null ? context.startedAt() : header.startedAt())
                .calculatedAt(scorecard.map(AgentOpsScorecard::getCalculatedAt).orElse(header == null ? null : header.calculatedAt()))
                .durationMs(header == null ? context.durationMs() : header.durationMs())
                .totalScore(scorecard.map(AgentOpsScorecard::getTotalScore).orElse(header == null ? null : header.totalScore()))
                .adjustedScore(header == null ? null : header.adjustedScore())
                .confidence(header == null ? null : header.confidence())
                .build();
    }

    private List<AgentEvaluationPanelResponse.AgentCatalogGroupDto> buildAgentCatalog(
            ResolvedContext context,
            AgentMetricsDashboardResponse dashboard
    ) {
        Map<String, List<AgentEvaluationPanelResponse.AgentCatalogItemDto>> byLevel = new LinkedHashMap<>();
        List.of("L6", "L5", "L4", "L3", "L2").forEach(level -> byLevel.put(level, new ArrayList<>()));
        Set<String> registeredNames = new LinkedHashSet<>();
        Map<String, AgentMetricsDashboardResponse.AgentMetricsRowDto> latestRunsByAgent = dashboard == null || dashboard.agents() == null
                ? Map.of()
                : dashboard.agents().stream()
                .filter(agent -> agent.agentName() != null && agent.lastRunId() != null)
                .collect(Collectors.toMap(
                        agent -> normalize(agent.agentName()),
                        Function.identity(),
                        (left, right) -> latestRun(left, right),
                        LinkedHashMap::new
                ));

        agentRegistryService.getAllAgents().stream()
                .sorted(Comparator
                        .comparing((AgentDefinition definition) -> levelRank(definition.level() == null ? null : definition.level().name()))
                        .thenComparing(AgentDefinition::name, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)))
                .forEach(definition -> {
                    String level = normalizeLevel(definition.level() == null ? null : definition.level().name());
                    byLevel.computeIfAbsent(level, ignored -> new ArrayList<>())
                            .add(catalogItem(definition, context, latestRunsByAgent.get(normalize(definition.name()))));
                    if (definition.name() != null) {
                        registeredNames.add(normalize(definition.name()));
                    }
                });

        if (context.agentName() != null && !context.agentName().isBlank()
                && !registeredNames.contains(normalize(context.agentName()))) {
            String level = normalizeLevel(context.agentLevel());
            byLevel.computeIfAbsent(level, ignored -> new ArrayList<>())
                    .add(AgentEvaluationPanelResponse.AgentCatalogItemDto.builder()
                            .name(context.agentName())
                            .description("Агент найден в данных текущего прогона")
                            .level(level)
                            .tags(List.of())
                            .lastRunId(context.runId())
                            .lastRunAt(context.startedAt() == null ? null : context.startedAt().toString())
                            .selected(true)
                            .build());
        }

        return byLevel.entrySet().stream()
                .filter(entry -> !entry.getValue().isEmpty())
                .map(entry -> AgentEvaluationPanelResponse.AgentCatalogGroupDto.builder()
                        .level(entry.getKey())
                        .title(levelTitle(entry.getKey()))
                        .total(entry.getValue().size())
                        .agents(entry.getValue())
                        .build())
                .toList();
    }

    private AgentEvaluationPanelResponse.AgentCatalogItemDto catalogItem(
            AgentDefinition definition,
            ResolvedContext context,
            AgentMetricsDashboardResponse.AgentMetricsRowDto latestRun
    ) {
        boolean selected = context.agentName() != null && definition.name() != null
                && definition.name().equalsIgnoreCase(context.agentName());
        return AgentEvaluationPanelResponse.AgentCatalogItemDto.builder()
                .name(definition.name())
                .description(definition.description())
                .implementationClass(definition.implementationClass())
                .level(definition.level() == null ? null : definition.level().name())
                .categoryCode(definition.category() == null ? null : definition.category().name())
                .categoryLabel(definition.category() == null ? null : definition.category().getDisplayName())
                .tags(definition.tags() == null ? List.of() : definition.tags())
                .promptTemplateName(definition.promptTemplateName())
                .lastRunId(selected ? context.runId() : latestRun == null ? null : latestRun.lastRunId())
                .lastRunAt(selected && context.startedAt() != null
                        ? context.startedAt().toString()
                        : latestRun != null && latestRun.lastRunAt() != null
                        ? latestRun.lastRunAt().toString()
                        : definition.lastRunAt())
                .selected(selected)
                .build();
    }

    private AgentMetricsDashboardResponse.AgentMetricsRowDto latestRun(
            AgentMetricsDashboardResponse.AgentMetricsRowDto left,
            AgentMetricsDashboardResponse.AgentMetricsRowDto right
    ) {
        if (left.lastRunAt() == null) {
            return right;
        }
        if (right.lastRunAt() == null) {
            return left;
        }
        return right.lastRunAt().isAfter(left.lastRunAt()) ? right : left;
    }

    private String normalizeLevel(String level) {
        if (level == null || level.isBlank()) {
            return "Без уровня";
        }
        return level.trim().toUpperCase(Locale.ROOT);
    }

    private int levelRank(String level) {
        return switch (normalizeLevel(level)) {
            case "L6" -> 0;
            case "L5" -> 1;
            case "L4" -> 2;
            case "L3" -> 3;
            case "L2" -> 4;
            default -> 5;
        };
    }

    private String levelTitle(String level) {
        return switch (normalizeLevel(level)) {
            case "L6" -> "Ядро сознания";
            case "L5" -> "Исполнительные губернаторы";
            case "L4" -> "Оркестраторы и командиры";
            case "L3" -> "Специалисты";
            case "L2" -> "Инструменты";
            default -> "Без уровня";
        };
    }

    private List<AgentEvaluationPanelResponse.KpiDto> buildKpis(
            ResolvedContext context,
            Optional<AgentOpsScorecard> scorecard,
            Optional<AgentOpsScorecard> baseline,
            Map<String, BigDecimal> currentGroupScores,
            Map<String, BigDecimal> baselineGroupScores,
            List<AgentOpsEvaluationRunScenario> scenarios,
            AgentMetricsDashboardResponse dashboard,
            RegressionOutcome regressionRisk
    ) {
        Map<String, AgentMetricsDashboardResponse.KpiDto> dashboardKpis = dashboard == null || dashboard.kpis() == null
                ? Map.of()
                : dashboard.kpis().stream()
                .filter(kpi -> kpi.key() != null)
                .collect(Collectors.toMap(
                        kpi -> normalize(kpi.key()),
                        Function.identity(),
                        (left, right) -> left,
                        LinkedHashMap::new
                ));
        List<AgentEvaluationPanelResponse.KpiDto> rows = new ArrayList<>();
        Map<String, KpiSpec> specs = new LinkedHashMap<>();
        if (scorecard.isPresent() || baseline.isPresent()) {
            specs.put("overall_score", new KpiSpec("overall_score", "Общий балл", null, null, false, "scorecard"));
        }
        currentGroupScores.keySet().forEach(key -> specs.putIfAbsent(
                normalize(key),
                new KpiSpec(normalize(key), labelForGroup(key), normalize(key), normalize(key), lowerIsBetter(key), "scorecard")
        ));
        baselineGroupScores.keySet().forEach(key -> specs.putIfAbsent(
                normalize(key),
                new KpiSpec(normalize(key), labelForGroup(key), normalize(key), normalize(key), lowerIsBetter(key), "scorecard")
        ));
        dashboardKpis.values().forEach(kpi -> specs.putIfAbsent(
                normalize(kpi.key()),
                new KpiSpec(normalize(kpi.key()), firstNonBlank(kpi.title(), labelForGroup(kpi.key())), normalize(kpi.key()),
                        normalize(kpi.key()), lowerIsBetter(firstNonBlank(kpi.sourceMetricCode(), kpi.key())), "dashboard")
        ));
        if (scenarios != null && !scenarios.isEmpty()) {
            specs.put("approval_rate", new KpiSpec("approval_rate", "Доля одобрения", null, null, false, "scenario"));
        }
        if (regressionRisk.value() != null) {
            specs.put("regression_risk", new KpiSpec("regression_risk", "Риск регрессии", null, null, true, "computed"));
        }

        for (KpiSpec required : specs.values()) {
            BigDecimal value = switch (required.key()) {
                case "overall_score" -> scorecard.map(AgentOpsScorecard::getTotalScore).orElse(null);
                case "approval_rate" -> approvalRate(scenarios);
                case "regression_risk" -> regressionRisk.value();
                default -> firstNonNull(
                        findGroupValue(currentGroupScores, required.groupCode(), required.dashboardKey()),
                        dashboardValue(dashboardKpis.get(required.dashboardKey()))
                );
            };
            BigDecimal baselineValue = switch (required.key()) {
                case "overall_score" -> baseline.map(AgentOpsScorecard::getTotalScore).orElse(null);
                case "regression_risk", "approval_rate" -> null;
                default -> findGroupValue(baselineGroupScores, required.groupCode(), required.dashboardKey());
            };
            AgentMetricsDashboardResponse.KpiDto dashboardKpi = dashboardKpis.get(required.dashboardKey());
            if (value == null && baselineValue == null && dashboardKpi == null) {
                continue;
            }
            BigDecimal delta = firstNonNull(delta(value, baselineValue), dashboardKpi == null ? null : dashboardKpi.delta());
            String direction = firstNonBlank(
                    value == null || baselineValue == null ? null : direction(value, baselineValue, required.lowerIsBetter()),
                    dashboardKpi == null ? null : dashboardKpi.deltaDirection()
            );
            rows.add(AgentEvaluationPanelResponse.KpiDto.builder()
                    .key(required.key())
                    .title(firstNonBlank(dashboardKpi == null ? null : dashboardKpi.title(), required.title()))
                    .value(round(value))
                    .formattedValue(firstNonBlank(dashboardKpi == null ? null : dashboardKpi.formattedValue(), formatValue(required.key(), value, dashboardKpi == null ? null : dashboardKpi.unit())))
                    .unit(unitFor(required.key(), dashboardKpi == null ? null : dashboardKpi.unit()))
                    .delta(round(delta))
                    .deltaUnit(dashboardKpi == null ? null : dashboardKpi.deltaUnit())
                    .deltaDirection(direction)
                    .severity(kpiSeverity(required.key(), value, required.lowerIsBetter(), dashboardKpi, regressionRisk))
                    .statusLabel(kpiStatusLabel(required.key(), value, required.lowerIsBetter(), dashboardKpi, regressionRisk))
                    .source(required.source())
                    .build());
        }
        return rows;
    }

    private List<AgentEvaluationPanelResponse.SecondaryMetricDto> buildSecondaryMetrics(
            ResolvedContext context,
            RunInspectorResponse inspector,
            AgentMetricsDashboardResponse dashboard
    ) {
        List<AgentEvaluationPanelResponse.SecondaryMetricDto> rows = new ArrayList<>();
        rows.add(secondary("status", "Статус прогона", statusLabelForRun(context.status()), null, severityForStatus(context.status()), "run"));
        rows.add(secondary("duration", "Длительность", formatDuration(context.durationMs()), null, "neutral", "run"));
        rows.add(secondary("model", "Модель", context.modelName(), null, "neutral", "run"));
        rows.add(secondary("confidence", "Уверенность", formatPercent(inspector == null || inspector.runHeader() == null ? null : inspector.runHeader().confidence()), null, "neutral", "inspector"));
        if (inspector != null && inspector.runHeader() != null) {
            rows.add(secondary("cost", "Стоимость", formatCurrency(inspector.runHeader().costUsd()), "USD", "neutral", "run"));
            rows.add(secondary("tokens", "Всего токенов", formatInteger(inspector.runHeader().totalTokens()), "токенов", "neutral", "run"));
            rows.add(secondary("raw_signals", "Сырые сигналы", String.valueOf(safeSize(inspector.rawSignals())), null, "neutral", "inspector"));
            rows.add(secondary("derived_signals", "Производные сигналы", String.valueOf(safeSize(inspector.derivedSignals())), null, "neutral", "inspector"));
            rows.add(secondary("tool_calls", "Вызовы инструментов", String.valueOf(safeSize(inspector.toolCalls())), null, "neutral", "trace"));
        }
        if (dashboard != null && dashboard.kpis() != null) {
            dashboard.kpis().stream()
                    .limit(6)
                    .forEach(kpi -> rows.add(secondary(
                            "dashboard_" + normalize(kpi.key()),
                            kpi.title(),
                            firstNonBlank(kpi.formattedValue(), formatDecimal(kpi.value())),
                            kpi.unit(),
                            severityForDashboard(kpi.severity()),
                            "dashboard"
                    )));
        }
        return rows.stream()
                .filter(row -> row.value() != null)
                .limit(16)
                .toList();
    }

    private List<AgentEvaluationPanelResponse.BaselineComparisonRowDto> buildBaselineComparison(
            AgentOpsScorecard current,
            AgentOpsScorecard baseline,
            Map<String, BigDecimal> currentGroupScores,
            Map<String, BigDecimal> baselineGroupScores,
            List<ScoringSimulationResponse.MetricScoreDto> currentMetricScores,
            List<ScoringSimulationResponse.MetricScoreDto> baselineMetricScores,
            RegressionOutcome regressionRisk
    ) {
        List<AgentEvaluationPanelResponse.BaselineComparisonRowDto> rows = new ArrayList<>();
        if (current != null || baseline != null) {
            rows.add(comparisonRow(
                    "overall_score",
                    "Общий балл",
                    baseline == null ? null : baseline.getTotalScore(),
                    current == null ? null : current.getTotalScore(),
                    false,
                    "scorecard"
            ));
        }
        if (regressionRisk.value() != null) {
            rows.add(comparisonRow(
                    "regression_risk",
                    "Риск регрессии",
                    null,
                    regressionRisk.value(),
                    true,
                    "computed"
            ));
        }

        Set<String> groupKeys = new LinkedHashSet<>();
        groupKeys.addAll(currentGroupScores.keySet());
        groupKeys.addAll(baselineGroupScores.keySet());
        groupKeys.stream()
                .limit(8)
                .map(key -> comparisonRow(key, labelForGroup(key), baselineGroupScores.get(key), currentGroupScores.get(key), lowerIsBetter(key), "group_scores"))
                .forEach(rows::add);

        Map<String, ScoringSimulationResponse.MetricScoreDto> baselineMetrics = baselineMetricScores.stream()
                .filter(metric -> metric.metricCode() != null)
                .collect(Collectors.toMap(
                        metric -> normalize(metric.metricCode()),
                        Function.identity(),
                        (left, right) -> left,
                        LinkedHashMap::new
                ));
        currentMetricScores.stream()
                .filter(metric -> metric.metricCode() != null)
                .limit(8)
                .map(metric -> {
                    ScoringSimulationResponse.MetricScoreDto baselineMetric = baselineMetrics.get(normalize(metric.metricCode()));
                    return comparisonRow(
                            metric.metricCode(),
                            firstNonBlank(metric.metricName(), metric.metricCode()),
                            baselineMetric == null ? null : baselineMetric.normalizedScore(),
                            metric.normalizedScore(),
                            lowerIsBetter(metric.metricCode()),
                            "metric_scores"
                    );
                })
                .forEach(rows::add);
        return rows.stream()
                .filter(row -> row.currentValue() != null || row.baselineValue() != null)
                .limit(16)
                .toList();
    }

    private AgentEvaluationPanelResponse.MetricProfileDto buildMetricProfile(
            Map<String, BigDecimal> currentGroupScores,
            Map<String, BigDecimal> baselineGroupScores
    ) {
        Set<String> keys = new LinkedHashSet<>();
        keys.addAll(currentGroupScores.keySet());
        keys.addAll(baselineGroupScores.keySet());
        List<AgentEvaluationPanelResponse.MetricProfileAxisDto> axes = keys.stream()
                .limit(10)
                .map(key -> AgentEvaluationPanelResponse.MetricProfileAxisDto.builder()
                        .key(key)
                        .label(labelForGroup(key))
                        .value(round(currentGroupScores.get(key)))
                        .baselineValue(round(baselineGroupScores.get(key)))
                        .severity(severityForValue(currentGroupScores.get(key), lowerIsBetter(key)))
                        .build())
                .toList();
        List<AgentEvaluationPanelResponse.MetricProfileAxisDto> baselineAxes = axes.stream()
                .map(axis -> AgentEvaluationPanelResponse.MetricProfileAxisDto.builder()
                        .key(axis.key())
                        .label(axis.label())
                        .value(axis.baselineValue())
                        .baselineValue(axis.baselineValue())
                        .severity(severityForValue(axis.baselineValue(), lowerIsBetter(axis.key())))
                        .build())
                .toList();
        return AgentEvaluationPanelResponse.MetricProfileDto.builder()
                .axes(axes)
                .baselineAxes(baselineAxes)
                .build();
    }

    private AgentEvaluationPanelResponse.TrendPanelDto buildTrends(
            ResolvedContext context,
            AgentMetricsDashboardResponse dashboard,
            List<AgentRunReadModel> history
    ) {
        List<AgentEvaluationPanelResponse.TrendSeriesDto> series = new ArrayList<>();
        if (dashboard != null && dashboard.agents() != null) {
            dashboard.agents().stream()
                    .filter(agent -> sameAgent(agent.agentName(), context.agentName()))
                    .findFirst()
                    .ifPresent(agent -> series.add(AgentEvaluationPanelResponse.TrendSeriesDto.builder()
                            .key("score")
                            .label("Оценка")
                            .unit("баллы")
                            .severity(severityForValue(agent.score(), false))
                            .points(agent.scoreTrend() == null ? List.of() : agent.scoreTrend().stream()
                                    .map(point -> AgentEvaluationPanelResponse.TrendPointDto.builder()
                                            .timestamp(point.timestamp())
                                            .value(round(point.value()))
                                            .build())
                                    .toList())
                            .build()));
        }
        trendFromHistory("duration", "Длительность", "ms", history, item -> item.durationMs() == null ? null : BigDecimal.valueOf(item.durationMs()))
                .ifPresent(series::add);
        trendFromHistory("cost", "Стоимость", "USD", history, item -> item.costUsd() == null ? null : BigDecimal.valueOf(item.costUsd()))
                .ifPresent(series::add);
        return AgentEvaluationPanelResponse.TrendPanelDto.builder()
                .series(series)
                .build();
    }

    private Optional<AgentEvaluationPanelResponse.TrendSeriesDto> trendFromHistory(
            String key,
            String label,
            String unit,
            List<AgentRunReadModel> history,
            Function<AgentRunReadModel, BigDecimal> valueExtractor
    ) {
        List<AgentEvaluationPanelResponse.TrendPointDto> points = history.stream()
                .sorted(Comparator.comparing(AgentRunReadModel::startedAt, Comparator.nullsLast(Comparator.naturalOrder())))
                .map(item -> AgentEvaluationPanelResponse.TrendPointDto.builder()
                        .timestamp(item.startedAt())
                        .value(valueExtractor.apply(item))
                        .build())
                .filter(point -> point.value() != null)
                .toList();
        if (points.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(AgentEvaluationPanelResponse.TrendSeriesDto.builder()
                .key(key)
                .label(label)
                .unit(unit)
                .severity("neutral")
                .points(points)
                .build());
    }

    private List<AgentEvaluationPanelResponse.QualityCheckRowDto> buildQualityChecks(
            RunInspectorResponse inspector,
            List<ScoringSimulationResponse.HardGateResultDto> hardGates
    ) {
        List<AgentEvaluationPanelResponse.QualityCheckRowDto> rows = new ArrayList<>();
        if (inspector != null && inspector.triggeredChecks() != null) {
            inspector.triggeredChecks().stream()
                    .map(check -> AgentEvaluationPanelResponse.QualityCheckRowDto.builder()
                            .code(check.code())
                            .name(check.name())
                            .source(check.source())
                            .severity(normalizeSeverity(check.severity(), check.status()))
                            .status(normalizeStatus(check.status()))
                            .badgeLabel(check.badgeLabel())
                            .description(check.description())
                            .signalCode(check.signalCode())
                            .metricCode(check.metricCode())
                            .actualValue(check.actualValue())
                            .expectedValue(check.expectedValue())
                            .scoreImpact(check.scoreImpact())
                            .blocking(isBlocking(check.status(), check.severity()))
                            .build())
                    .forEach(rows::add);
        }
        hardGates.stream()
                .map(gate -> AgentEvaluationPanelResponse.QualityCheckRowDto.builder()
                        .code("hard_gate_" + firstNonBlank(gate.metricCode(), "metric"))
                        .name(firstNonBlank(gate.metricName(), gate.metricCode()))
                        .source("hard_gate")
                        .severity(gate.passed() ? "pass" : "fail")
                        .status(gate.passed() ? "passed" : "failed")
                        .badgeLabel(gate.statusLabel())
                        .description(gate.reason())
                        .metricCode(gate.metricCode())
                        .actualValue(gate.actualValue())
                        .expectedValue(gate.thresholdLabel())
                        .blocking(!gate.passed() && isHardBlock(gate.hardGateAction()))
                        .build())
                .forEach(rows::add);
        return rows.stream()
                .filter(distinctBy(AgentEvaluationPanelResponse.QualityCheckRowDto::code))
                .limit(30)
                .toList();
    }

    private AgentEvaluationPanelResponse.TracePanelDto buildTrace(
            RunInspectorResponse inspector,
            RunLineageResponse lineage
    ) {
        List<AgentEvaluationPanelResponse.TraceTimelineRowDto> timeline = new ArrayList<>();
        if (inspector != null && inspector.traceEvents() != null && !inspector.traceEvents().isEmpty()) {
            inspector.traceEvents().stream()
                    .map(event -> AgentEvaluationPanelResponse.TraceTimelineRowDto.builder()
                            .id(event.id() == null ? null : event.id().toString())
                            .parentId(event.parentEventId() == null ? null : event.parentEventId().toString())
                            .type(event.eventType())
                            .name(event.name())
                            .status(event.status())
                            .startedAt(event.startedAt())
                            .completedAt(event.completedAt())
                            .offsetMs(event.offsetMs())
                            .durationMs(event.durationMs())
                            .payload(event.payload())
                            .build())
                    .forEach(timeline::add);
        } else if (lineage != null && lineage.eventRows() != null) {
            lineage.eventRows().stream()
                    .map(event -> AgentEvaluationPanelResponse.TraceTimelineRowDto.builder()
                            .id(event.eventId() == null ? null : event.eventId().toString())
                            .type(event.eventType())
                            .name(firstNonBlank(event.metricName(), event.derivedSignalCode(), event.rawSignalCode()))
                            .status(event.eventStatus())
                            .startedAt(event.eventTime())
                            .offsetMs(null)
                            .durationMs(null)
                            .payload(event.payload())
                            .build())
                    .forEach(timeline::add);
        }
        List<AgentEvaluationPanelResponse.ToolCallRowDto> toolCalls = inspector == null || inspector.toolCalls() == null
                ? List.of()
                : inspector.toolCalls().stream()
                .map(tool -> AgentEvaluationPanelResponse.ToolCallRowDto.builder()
                        .id(tool.id() == null ? null : tool.id().toString())
                        .name(tool.name())
                        .status(tool.status())
                        .startedAt(tool.startedAt())
                        .offsetMs(tool.offsetMs())
                        .durationMs(tool.durationMs())
                        .inputSummary(tool.inputSummary())
                        .outputSummary(tool.outputSummary())
                        .errorMessage(tool.errorMessage())
                        .payload(tool.payload())
                        .build())
                .toList();
        Long duration = timeline.stream()
                .map(AgentEvaluationPanelResponse.TraceTimelineRowDto::durationMs)
                .filter(Objects::nonNull)
                .reduce(0L, Long::sum);
        return AgentEvaluationPanelResponse.TracePanelDto.builder()
                .summary(AgentEvaluationPanelResponse.TraceSummaryDto.builder()
                        .eventCount(timeline.size())
                        .toolCallCount(toolCalls.size())
                        .durationMs(duration == 0 ? null : duration)
                        .status(timeline.stream().anyMatch(row -> isFailure(row.status())) ? "attention" : "passed")
                        .build())
                .timeline(timeline)
                .toolCalls(toolCalls)
                .build();
    }

    private AgentEvaluationPanelResponse.DataTabsDto buildDataTabs(
            Optional<AgentRunReadModel> run,
            RunInspectorResponse inspector,
            List<AgentOpsMetricResult> metricResults,
            List<ScoringSimulationResponse.MetricScoreDto> metricScores
    ) {
        return AgentEvaluationPanelResponse.DataTabsDto.builder()
                .input(run.map(value -> jsonService.read(value.inputPayload(), OBJECT_MAP, Map.<String, Object>of())).orElseGet(Map::of))
                .output(run.map(value -> jsonService.read(value.outputResult(), OBJECT_MAP, Map.<String, Object>of())).orElseGet(Map::of))
                .rawSignals(inspector == null || inspector.rawSignals() == null ? List.of() : inspector.rawSignals())
                .derivedSignals(inspector == null || inspector.derivedSignals() == null ? List.of() : inspector.derivedSignals())
                .metricsImpact(buildMetricsImpact(inspector, metricResults, metricScores))
                .extractedSignals(inspector == null || inspector.extractedSignals() == null ? List.of() : inspector.extractedSignals())
                .selectedContext(inspector == null ? null : inspector.selectedContext())
                .build();
    }

    private List<RunInspectorResponse.MetricImpactDto> buildMetricsImpact(
            RunInspectorResponse inspector,
            List<AgentOpsMetricResult> metricResults,
            List<ScoringSimulationResponse.MetricScoreDto> metricScores
    ) {
        if (inspector != null && inspector.metricsImpact() != null && !inspector.metricsImpact().isEmpty()) {
            return inspector.metricsImpact();
        }
        if (metricResults != null && !metricResults.isEmpty()) {
            return metricResults.stream()
                    .filter(result -> result.getMetricCode() != null)
                    .map(this::metricImpactFromResult)
                    .toList();
        }
        if (metricScores == null || metricScores.isEmpty()) {
            return List.of();
        }
        return metricScores.stream()
                .filter(score -> score.metricCode() != null)
                .map(this::metricImpactFromScore)
                .toList();
    }

    private RunInspectorResponse.MetricImpactDto metricImpactFromResult(AgentOpsMetricResult result) {
        Map<String, Object> provenance = jsonService.toMap(result.getProvenance());
        return RunInspectorResponse.MetricImpactDto.builder()
                .metricResultId(result.getId())
                .metricCode(result.getMetricCode())
                .metricName(result.getMetricName())
                .groupCode(result.getGroupCode())
                .groupName(result.getGroupName())
                .rawValue(result.getRawValue())
                .normalizedScore(result.getNormalizedScore())
                .weightPercent(result.getWeightPercent())
                .contribution(result.getContribution())
                .status(result.getStatus())
                .missingDataReason(result.getMissingDataReason())
                .signalCodes(signalCodesFromProvenance(provenance))
                .provenance(provenance)
                .build();
    }

    private RunInspectorResponse.MetricImpactDto metricImpactFromScore(ScoringSimulationResponse.MetricScoreDto score) {
        return RunInspectorResponse.MetricImpactDto.builder()
                .metricCode(score.metricCode())
                .metricName(score.metricName())
                .groupCode(score.groupCode())
                .groupName(score.groupName())
                .rawValue(score.rawValue())
                .normalizedScore(score.normalizedScore())
                .weightPercent(score.weightPercent())
                .contribution(score.contribution())
                .status(score.status())
                .missingDataReason(score.reason())
                .signalCodes(List.of())
                .provenance(Map.of(
                        "source", "scorecard_metric_scores",
                        "impactMode", score.impactMode() == null ? "" : score.impactMode(),
                        "hardGate", score.hardGate(),
                        "normalizationApplied", score.normalizationApplied()
                ))
                .build();
    }

    private List<String> signalCodesFromProvenance(Map<String, Object> provenance) {
        return List.of("signalCodes", "usedSignalCodes", "signals").stream()
                .map(provenance::get)
                .flatMap(value -> stringValues(value).stream())
                .distinct()
                .toList();
    }

    private List<String> stringValues(Object value) {
        if (value == null) {
            return List.of();
        }
        if (value instanceof Iterable<?> items) {
            List<String> result = new ArrayList<>();
            items.forEach(item -> {
                if (item != null && !item.toString().isBlank()) {
                    result.add(item.toString());
                }
            });
            return result;
        }
        if (value instanceof String text && !text.isBlank()) {
            return List.of(text);
        }
        return List.of();
    }

    private List<AgentEvaluationPanelResponse.ArtifactDto> buildArtifacts(
            RunInspectorResponse inspector,
            RunLineageResponse lineage
    ) {
        Map<String, AgentEvaluationPanelResponse.ArtifactDto> artifacts = new LinkedHashMap<>();
        if (inspector != null && inspector.evidence() != null) {
            inspector.evidence().stream()
                    .map(item -> AgentEvaluationPanelResponse.ArtifactDto.builder()
                            .id(item.id())
                            .runId(item.runId())
                            .artifactType(item.artifactType())
                            .name(item.name())
                            .uri(item.uri())
                            .contentHash(item.contentHash())
                            .metadata(item.metadata())
                            .createdAt(item.createdAt())
                            .source("inspector")
                            .build())
                    .forEach(item -> artifacts.put(artifactKey(item), item));
        }
        if (lineage != null && lineage.relatedArtifacts() != null) {
            lineage.relatedArtifacts().stream()
                    .map(item -> AgentEvaluationPanelResponse.ArtifactDto.builder()
                            .id(item.id())
                            .runId(item.runId())
                            .artifactType(item.artifactType())
                            .name(item.name())
                            .uri(item.uri())
                            .contentHash(item.contentHash())
                            .metadata(item.metadata())
                            .createdAt(item.createdAt())
                            .source("lineage")
                            .build())
                    .forEach(item -> artifacts.putIfAbsent(artifactKey(item), item));
        }
        return artifacts.values().stream()
                .limit(20)
                .toList();
    }

    private List<AgentEvaluationPanelResponse.RunHistoryRowDto> buildRunHistory(
            List<AgentRunReadModel> history,
            List<AgentOpsScorecard> scorecards
    ) {
        Map<UUID, AgentOpsScorecard> scorecardByRunId = Optional.ofNullable(scorecards).orElse(List.of()).stream()
                .filter(scorecard -> scorecard.getRunId() != null)
                .collect(Collectors.toMap(
                        AgentOpsScorecard::getRunId,
                        Function.identity(),
                        (left, right) -> left.getCalculatedAt() != null
                                && right.getCalculatedAt() != null
                                && left.getCalculatedAt().isAfter(right.getCalculatedAt())
                                ? left
                                : right,
                        LinkedHashMap::new
                ));
        List<AgentRunReadModel> ordered = history.stream()
                .sorted(Comparator.comparing(AgentRunReadModel::startedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(10)
                .toList();
        return ordered.stream()
                .map(run -> {
                    AgentOpsScorecard scorecard = scorecardByRunId.get(run.id());
                    BigDecimal totalScore = scorecard == null ? null : scorecard.getTotalScore();
                    BigDecimal previousScore = previousScore(ordered, scorecardByRunId, run.id());
                    return AgentEvaluationPanelResponse.RunHistoryRowDto.builder()
                            .runId(run.id())
                            .status(run.status())
                            .verdict(firstNonBlank(scorecard == null ? null : scorecard.getVerdict(), run.verdict()))
                            .startedAt(run.startedAt())
                            .durationMs(run.durationMs())
                            .costUsd(run.costUsd() == null ? null : BigDecimal.valueOf(run.costUsd()))
                            .totalTokens(run.totalTokens())
                            .totalScore(totalScore)
                            .scoreDelta(delta(totalScore, previousScore))
                            .modelName(run.modelName())
                            .build();
                })
                .toList();
    }

    private BigDecimal previousScore(
            List<AgentRunReadModel> orderedHistory,
            Map<UUID, AgentOpsScorecard> scorecardByRunId,
            UUID runId
    ) {
        for (int index = 0; index < orderedHistory.size(); index++) {
            if (!Objects.equals(orderedHistory.get(index).id(), runId)) {
                continue;
            }
            for (int next = index + 1; next < orderedHistory.size(); next++) {
                AgentOpsScorecard previous = scorecardByRunId.get(orderedHistory.get(next).id());
                if (previous != null && previous.getTotalScore() != null) {
                    return previous.getTotalScore();
                }
            }
            return null;
        }
        return null;
    }

    private List<AgentEvaluationPanelResponse.FailedAssertionDto> buildFailedAssertions(
            RunInspectorResponse inspector,
            List<ScoringSimulationResponse.HardGateResultDto> hardGates,
            List<AgentOpsEvaluationRunScenario> scenarios
    ) {
        List<AgentEvaluationPanelResponse.FailedAssertionDto> rows = new ArrayList<>();
        hardGates.stream()
                .filter(gate -> !gate.passed())
                .map(gate -> AgentEvaluationPanelResponse.FailedAssertionDto.builder()
                        .code("hard_gate_" + firstNonBlank(gate.metricCode(), "metric"))
                        .title(firstNonBlank(gate.metricName(), gate.metricCode(), "Hard gate"))
                        .source("hard_gate")
                        .severity(isHardBlock(gate.hardGateAction()) ? "critical" : "high")
                        .status("failed")
                        .expectedValue(gate.thresholdLabel())
                        .actualValue(gate.actualValue())
                        .metricCode(gate.metricCode())
                        .build())
                .forEach(rows::add);
        if (inspector != null) {
            if (inspector.triggeredChecks() != null) {
                inspector.triggeredChecks().stream()
                        .filter(check -> isBlocking(check.status(), check.severity()))
                        .map(check -> AgentEvaluationPanelResponse.FailedAssertionDto.builder()
                                .code(check.code())
                                .title(firstNonBlank(check.name(), check.code()))
                                .source(check.source())
                                .severity(normalizeSeverity(check.severity(), check.status()))
                                .status(normalizeStatus(check.status()))
                                .expectedValue(check.expectedValue())
                                .actualValue(check.actualValue())
                                .metricCode(check.metricCode())
                                .signalCode(check.signalCode())
                                .build())
                        .forEach(rows::add);
            }
            if (inspector.missingSignals() != null) {
                inspector.missingSignals().stream()
                        .map(missing -> AgentEvaluationPanelResponse.FailedAssertionDto.builder()
                                .code("missing_" + missing.signalCode())
                                .title(firstNonBlank(missing.displayName(), missing.signalCode()))
                                .source("missing_signal")
                                .severity(missing.delayed() ? "medium" : "high")
                                .status("missing")
                                .expectedValue(missing.expectedFrequency())
                                .actualValue("missing")
                                .signalCode(missing.signalCode())
                                .build())
                        .forEach(rows::add);
            }
            if (inspector.suspiciousValues() != null) {
                inspector.suspiciousValues().stream()
                        .filter(value -> isHighSeverity(value.severity()))
                        .map(value -> AgentEvaluationPanelResponse.FailedAssertionDto.builder()
                                .code("suspicious_" + value.signalCode())
                                .title(firstNonBlank(value.displayName(), value.signalCode()))
                                .source("suspicious_value")
                                .severity(normalizeSeverity(value.severity(), null))
                                .status("attention")
                                .expectedValue(value.threshold())
                                .actualValue(value.value())
                                .signalCode(value.signalCode())
                                .build())
                        .forEach(rows::add);
            }
        }
        scenarios.stream()
                .filter(scenario -> isFailure(scenario.getVerdict()) || isFailure(scenario.getStatus()) || scenario.isEscalationRequired())
                .map(scenario -> AgentEvaluationPanelResponse.FailedAssertionDto.builder()
                        .code("scenario_" + scenarioCode(scenario))
                        .title(scenarioTitle(scenario))
                        .source("scenario")
                        .severity(scenario.isEscalationRequired() ? "high" : normalizeSeverity(scenario.getRiskLevel(), scenario.getVerdict()))
                        .status(firstNonBlank(scenario.getVerdict(), scenario.getStatus()))
                        .actualValue(scenario.getScore())
                        .scenarioCode(scenarioCode(scenario))
                        .build())
                .forEach(rows::add);
        return rows.stream()
                .sorted(Comparator
                        .comparingInt((AgentEvaluationPanelResponse.FailedAssertionDto row) -> severityRank(row.severity()))
                        .thenComparing(AgentEvaluationPanelResponse.FailedAssertionDto::code))
                .filter(distinctBy(AgentEvaluationPanelResponse.FailedAssertionDto::code))
                .limit(30)
                .toList();
    }

    private AgentEvaluationPanelResponse.ScenarioCoverageDto buildScenarioCoverage(
            List<AgentOpsEvaluationRunScenario> scenarios,
            Map<String, BigDecimal> currentGroupScores
    ) {
        List<String> columns = currentGroupScores.keySet().stream()
                .limit(7)
                .toList();
        List<AgentEvaluationPanelResponse.ScenarioCoverageRowDto> rows = scenarios.stream()
                .map(scenario -> {
                    String status = scenarioStatus(scenario);
                    return AgentEvaluationPanelResponse.ScenarioCoverageRowDto.builder()
                            .scenarioId(scenario.getScenarioId())
                            .scenarioCode(scenarioCode(scenario))
                            .title(scenarioTitle(scenario))
                            .status(status)
                            .score(round(scenario.getScore()))
                            .verdict(scenario.getVerdict())
                            .riskLevel(scenario.getRiskLevel())
                            .escalationRequired(scenario.isEscalationRequired())
                            .cells(columns.stream()
                                    .map(column -> AgentEvaluationPanelResponse.ScenarioCoverageCellDto.builder()
                                            .metricKey(column)
                                            .status(mergeScenarioAndMetricStatus(status, currentGroupScores.get(column)))
                                            .value(round(currentGroupScores.get(column)))
                                            .label(labelForGroup(column))
                                            .build())
                                    .toList())
                            .build();
                })
                .toList();
        int failed = (int) rows.stream().filter(row -> isFailure(row.status())).count();
        int warning = (int) rows.stream().filter(row -> isWarn(row.status())).count();
        int passed = Math.max(rows.size() - failed - warning, 0);
        return AgentEvaluationPanelResponse.ScenarioCoverageDto.builder()
                .total(rows.size())
                .passed(passed)
                .warning(warning)
                .failed(failed)
                .metricColumns(columns)
                .rows(rows)
                .build();
    }

    private List<AgentEvaluationPanelResponse.PanelRecommendationDto> buildRecommendations(
            RunInspectorResponse inspector,
            List<RecommendationResponse> persistedRecommendations
    ) {
        List<AgentEvaluationPanelResponse.PanelRecommendationDto> rows = new ArrayList<>();
        if (inspector != null && inspector.recommendations() != null) {
            inspector.recommendations().stream()
                    .map(recommendation -> AgentEvaluationPanelResponse.PanelRecommendationDto.builder()
                            .code(recommendation.code())
                            .title(recommendation.title())
                            .description(recommendation.description())
                            .priority(recommendation.priority())
                            .status("open")
                            .metricCode(recommendation.metricCode())
                            .signalCode(recommendation.signalCode())
                            .expectedImpact(recommendation.expectedImpact())
                            .build())
                    .forEach(rows::add);
        }
        persistedRecommendations.stream()
                .map(recommendation -> AgentEvaluationPanelResponse.PanelRecommendationDto.builder()
                        .code(recommendation.id() == null ? recommendation.title() : recommendation.id().toString())
                        .title(recommendation.title())
                        .description(recommendation.description())
                        .priority(recommendation.priority())
                        .status(recommendation.status())
                        .metricCode(null)
                        .signalCode(null)
                        .sourceId(recommendation.sourceId())
                        .build())
                .forEach(rows::add);
        return rows.stream()
                .filter(row -> row.title() != null)
                .filter(distinctBy(row -> normalize(row.title())))
                .limit(12)
                .toList();
    }

    private AgentEvaluationPanelResponse.RelatedEntitiesDto buildRelatedEntities(
            Optional<AgentRunReadModel> run,
            RunInspectorResponse inspector,
            RunLineageResponse lineage
    ) {
        Map<String, Object> input = run.map(value -> jsonService.read(value.inputPayload(), OBJECT_MAP, Map.<String, Object>of())).orElseGet(Map::of);
        Map<String, Object> output = run.map(value -> jsonService.read(value.outputResult(), OBJECT_MAP, Map.<String, Object>of())).orElseGet(Map::of);
        List<AgentEvaluationPanelResponse.RelatedEntityDto> requirements = extractEntities(input, output, "requirement", "requirement");
        List<AgentEvaluationPanelResponse.RelatedEntityDto> testCases = extractEntities(input, output, "test", "test_case");
        List<AgentEvaluationPanelResponse.RelatedEntityDto> documents = new ArrayList<>(extractEntities(input, output, "document", "document"));
        buildArtifacts(inspector, lineage).stream()
                .filter(artifact -> containsAny(artifact.artifactType(), "doc", "evidence", "report"))
                .map(artifact -> AgentEvaluationPanelResponse.RelatedEntityDto.builder()
                        .id(artifact.id() == null ? artifact.uri() : artifact.id().toString())
                        .label(firstNonBlank(artifact.name(), artifact.uri(), artifact.artifactType()))
                        .type(firstNonBlank(artifact.artifactType(), "artifact"))
                        .status("linked")
                        .relation("evidence")
                        .uri(artifact.uri())
                        .build())
                .forEach(documents::add);
        List<AgentEvaluationPanelResponse.RelatedEntityDto> tools = inspector == null || inspector.toolCalls() == null
                ? List.of()
                : inspector.toolCalls().stream()
                .filter(tool -> tool.name() != null)
                .map(tool -> AgentEvaluationPanelResponse.RelatedEntityDto.builder()
                        .id(tool.id() == null ? tool.name() : tool.id().toString())
                        .label(tool.name())
                        .type("tool")
                        .status(tool.status())
                        .relation("called")
                        .build())
                .filter(distinctBy(AgentEvaluationPanelResponse.RelatedEntityDto::label))
                .limit(10)
                .toList();
        List<AgentEvaluationPanelResponse.RelatedEntityDto> childAgents = extractEntities(input, output, "agent", "child_agent");
        return AgentEvaluationPanelResponse.RelatedEntitiesDto.builder()
                .requirements(requirements.stream().limit(10).toList())
                .testCases(testCases.stream().limit(10).toList())
                .documents(documents.stream().filter(distinctBy(AgentEvaluationPanelResponse.RelatedEntityDto::id)).limit(10).toList())
                .tools(tools)
                .childAgents(childAgents.stream().limit(10).toList())
                .build();
    }

    private AgentEvaluationPanelResponse.VerdictRailDto buildVerdictRail(
            ResolvedContext context,
            Optional<AgentOpsScorecard> scorecard,
            Map<String, BigDecimal> currentGroupScores,
            List<AgentEvaluationPanelResponse.QualityCheckRowDto> qualityChecks,
            List<AgentEvaluationPanelResponse.FailedAssertionDto> failedAssertions,
            RegressionOutcome regressionRisk,
            List<ScoringSimulationResponse.MetricScoreDto> metricScores,
            List<AgentOpsMetricResult> metricResults
    ) {
        List<String> blockers = new ArrayList<>(regressionRisk.blockers());
        qualityChecks.stream()
                .filter(AgentEvaluationPanelResponse.QualityCheckRowDto::blocking)
                .map(check -> firstNonBlank(check.name(), check.code()))
                .forEach(blockers::add);
        failedAssertions.stream()
                .filter(assertion -> isHighSeverity(assertion.severity()))
                .map(assertion -> firstNonBlank(assertion.title(), assertion.code()))
                .forEach(blockers::add);
        String verdict = scorecard.map(AgentOpsScorecard::getVerdict).orElse(context.verdict());
        BigDecimal score = scorecard.map(AgentOpsScorecard::getTotalScore).orElse(null);
        boolean canApproveBaseline = blockers.isEmpty()
                && scorecard.isPresent()
                && regressionRisk.value() != null
                && !isFailure(verdict)
                && regressionRisk.value().compareTo(BigDecimal.valueOf(35)) < 0
                && (score == null || score.compareTo(BigDecimal.valueOf(70)) >= 0);
        boolean hasScorecard = scorecard.isPresent();
        return AgentEvaluationPanelResponse.VerdictRailDto.builder()
                .verdict(verdict)
                .status(canApproveBaseline ? "approvable" : blockers.isEmpty() && !hasScorecard ? "no_data" : "requires_attention")
                .score(round(score))
                .maxScore(ONE_HUNDRED)
                .title(blockers.isEmpty() && !hasScorecard ? "Нет оценки" : verdictTitle(verdict, blockers))
                .message(blockers.isEmpty() && !hasScorecard ? "Scorecard для этого запуска не найден; панель показывает только фактические runtime-данные." : verdictMessage(verdict, blockers, regressionRisk))
                .canApproveBaseline(canApproveBaseline)
                .regressionRisk(AgentEvaluationPanelResponse.RegressionRiskDto.builder()
                        .value(round(regressionRisk.value()))
                        .status(regressionRisk.status())
                        .label(regressionRisk.label())
                        .formula(regressionRisk.formula())
                        .blockers(regressionRisk.blockers())
                        .build())
                .blockers(blockers.stream().filter(Objects::nonNull).distinct().limit(8).toList())
                .weightedScores(buildWeightedScores(currentGroupScores, metricScores, metricResults))
                .build();
    }

    private List<AgentEvaluationPanelResponse.WeightedScoreDto> buildWeightedScores(
            Map<String, BigDecimal> currentGroupScores,
            List<ScoringSimulationResponse.MetricScoreDto> metricScores,
            List<AgentOpsMetricResult> metricResults
    ) {
        Map<String, BigDecimal> weights = groupWeights(metricScores, metricResults);
        return currentGroupScores.entrySet().stream()
                .limit(10)
                .map(entry -> AgentEvaluationPanelResponse.WeightedScoreDto.builder()
                        .key(entry.getKey())
                        .label(labelForGroup(entry.getKey()))
                        .value(round(entry.getValue()))
                        .weightPercent(weights.get(normalize(entry.getKey())))
                        .severity(severityForValue(entry.getValue(), lowerIsBetter(entry.getKey())))
                        .build())
                .toList();
    }

    private Map<String, BigDecimal> groupWeights(
            List<ScoringSimulationResponse.MetricScoreDto> metricScores,
            List<AgentOpsMetricResult> metricResults
    ) {
        Map<String, BigDecimal> weights = new LinkedHashMap<>();
        Optional.ofNullable(metricScores).orElse(List.of()).stream()
                .filter(metric -> metric.groupCode() != null)
                .forEach(metric -> addWeight(weights, metric.groupCode(), firstNonNull(metric.effectiveWeightPercent(), metric.weightPercent())));
        Map<String, BigDecimal> resultWeights = new LinkedHashMap<>();
        Optional.ofNullable(metricResults).orElse(List.of()).stream()
                .filter(metric -> metric.getGroupCode() != null)
                .forEach(metric -> addWeight(resultWeights, metric.getGroupCode(), metric.getWeightPercent()));
        resultWeights.forEach(weights::putIfAbsent);
        return weights;
    }

    private void addWeight(Map<String, BigDecimal> weights, String groupCode, BigDecimal weight) {
        if (groupCode == null || weight == null) {
            return;
        }
        weights.merge(normalize(groupCode), weight, BigDecimal::add);
    }

    private RegressionOutcome calculateRegressionRisk(
            AgentOpsScorecard current,
            AgentOpsScorecard baseline,
            List<ScoringSimulationResponse.HardGateResultDto> hardGates,
            RunInspectorResponse inspector,
            AgentMetricsDashboardResponse dashboard
    ) {
        List<String> blockers = new ArrayList<>();
        BigDecimal scoreRisk = BigDecimal.ZERO;
        if (current != null && baseline != null && current.getTotalScore() != null && baseline.getTotalScore() != null) {
            BigDecimal drop = baseline.getTotalScore().subtract(current.getTotalScore());
            if (drop.compareTo(BigDecimal.ZERO) > 0) {
                scoreRisk = drop.multiply(BigDecimal.valueOf(2)).min(ONE_HUNDRED);
                if (drop.compareTo(BigDecimal.valueOf(8)) >= 0) {
                    blockers.add("Оценка снизилась на " + formatDecimal(drop) + " п. относительно базового прогона");
                }
            }
        }
        long failedHardGates = hardGates.stream().filter(gate -> !gate.passed()).count();
        BigDecimal hardGateRisk = BigDecimal.valueOf(Math.min(100, failedHardGates * 35));
        if (failedHardGates > 0) {
            blockers.add("Нарушений жестких порогов: " + failedHardGates);
        }
        List<RunInspectorResponse.TriggeredCheckDto> checks = inspector == null || inspector.triggeredChecks() == null
                ? List.of()
                : inspector.triggeredChecks();
        long failedChecks = checks.stream().filter(check -> isBlocking(check.status(), check.severity())).count();
        BigDecimal qualityRisk = checks.isEmpty()
                ? BigDecimal.ZERO
                : BigDecimal.valueOf(failedChecks)
                .multiply(ONE_HUNDRED)
                .divide(BigDecimal.valueOf(checks.size()), 2, RoundingMode.HALF_UP);
        if (failedChecks > 0) {
            blockers.add("Блокирующих проверок качества: " + failedChecks);
        }
        BigDecimal dashboardRisk = dashboardRisk(dashboard);
        boolean hasRiskEvidence = (current != null && baseline != null && current.getTotalScore() != null && baseline.getTotalScore() != null)
                || failedHardGates > 0
                || !checks.isEmpty()
                || dashboardRisk.compareTo(BigDecimal.ZERO) > 0;
        if (!hasRiskEvidence) {
            return new RegressionOutcome(
                    null,
                    null,
                    null,
                    null,
                    blockers.stream().distinct().toList()
            );
        }
        BigDecimal risk = scoreRisk.multiply(BigDecimal.valueOf(0.35))
                .add(hardGateRisk.multiply(BigDecimal.valueOf(0.30)))
                .add(qualityRisk.multiply(BigDecimal.valueOf(0.20)))
                .add(dashboardRisk.multiply(BigDecimal.valueOf(0.15)))
                .min(ONE_HUNDRED);
        String status = risk.compareTo(BigDecimal.valueOf(70)) >= 0
                ? "fail"
                : risk.compareTo(BigDecimal.valueOf(35)) >= 0 ? "warn" : "pass";
        String label = status.equals("fail") ? "Высокий" : status.equals("warn") ? "Умеренный" : "Низкий";
        return new RegressionOutcome(
                round(risk),
                status,
                label,
                "score_drop*0.35 + hard_gates*0.30 + quality_checks*0.20 + dashboard_risk*0.15",
                blockers.stream().distinct().toList()
        );
    }

    private BigDecimal dashboardRisk(AgentMetricsDashboardResponse dashboard) {
        if (dashboard == null) {
            return BigDecimal.ZERO;
        }
        BigDecimal risk = BigDecimal.ZERO;
        if (dashboard.topRisks() != null) {
            risk = risk.add(BigDecimal.valueOf(dashboard.topRisks().stream().filter(r -> isHighSeverity(r.severity())).count() * 20L));
            risk = risk.add(BigDecimal.valueOf(dashboard.topRisks().stream().filter(r -> isWarn(r.severity())).count() * 8L));
        }
        if (dashboard.hardGateSummary() != null && dashboard.hardGateSummary().totalViolations() > 0) {
            risk = risk.add(BigDecimal.valueOf(Math.min(60, dashboard.hardGateSummary().totalViolations() * 20)));
        }
        if (dashboard.degradingMetrics() != null) {
            risk = risk.add(BigDecimal.valueOf(Math.min(40, dashboard.degradingMetrics().size() * 8)));
        }
        return risk.min(ONE_HUNDRED);
    }

    private Map<String, BigDecimal> currentGroupScores(
            Optional<AgentOpsScorecard> scorecard,
            RunInspectorResponse inspector,
            List<AgentOpsMetricResult> metricResults
    ) {
        Map<String, BigDecimal> values = new LinkedHashMap<>();
        if (inspector != null && inspector.scoreSummary() != null && inspector.scoreSummary().groups() != null) {
            inspector.scoreSummary().groups().stream()
                    .filter(group -> group.code() != null)
                    .forEach(group -> values.put(normalize(group.code()), firstNonNull(group.normalizedScore(), group.value())));
        }
        if (values.isEmpty() && scorecard.isPresent()) {
            values.putAll(jsonService.read(scorecard.get().getGroupScores(), GROUP_SCORE_MAP, Map.<String, BigDecimal>of()));
        }
        if (values.isEmpty() && metricResults != null) {
            metricResults.stream()
                    .filter(metric -> metric.getGroupCode() != null)
                    .collect(Collectors.groupingBy(
                            metric -> normalize(metric.getGroupCode()),
                            LinkedHashMap::new,
                            Collectors.mapping(
                                    metric -> firstNonNull(metric.getNormalizedScore(), BigDecimal.ZERO),
                                    Collectors.reducing(BigDecimal.ZERO, BigDecimal::add)
                            )
                    ))
                    .forEach(values::put);
        }
        return values;
    }

    private ResolvedContext resolveContext(
            UUID runId,
            Optional<AgentRunReadModel> run,
            Optional<AgentOpsScorecard> scorecard,
            UUID modelVersionId,
            UUID projectId,
            Instant start,
            Instant end,
            Instant compareStart,
            Instant compareEnd
    ) {
        AgentRunReadModel runModel = run.orElse(null);
        AgentOpsScorecard scorecardModel = scorecard.orElse(null);
        UUID resolvedModelVersionId = firstNonNull(modelVersionId, scorecard.map(AgentOpsScorecard::getModelVersionId).orElse(null));
        Map<String, Object> input = runModel == null
                ? Map.of()
                : jsonService.read(runModel.inputPayload(), OBJECT_MAP, Map.<String, Object>of());
        UUID resolvedProjectId = firstNonNull(
                projectId,
                scorecard.map(AgentOpsScorecard::getProjectId).orElse(null),
                inputUuid(input, "projectId", "project_id")
        );
        OffsetDateTime startedAt = runModel == null ? null : runModel.startedAt();
        String resolvedAgentName = firstNonBlank(
                scorecardModel == null ? null : scorecardModel.getAgentName(),
                runModel == null ? null : runModel.agentName()
        );
        OffsetDateTime resolvedEnd = firstNonNull(
                toOffset(end),
                scorecardModel == null ? null : scorecardModel.getPeriodEnd(),
                startedAt,
                OffsetDateTime.now(ZoneOffset.UTC)
        );
        OffsetDateTime resolvedStart = firstNonNull(
                toOffset(start),
                scorecardModel == null ? null : scorecardModel.getPeriodStart(),
                resolvedEnd.minusDays(30)
        );
        if (resolvedStart.isAfter(resolvedEnd)) {
            resolvedStart = resolvedEnd.minusDays(30);
        }
        Duration duration = Duration.between(resolvedStart, resolvedEnd);
        if (duration.isNegative() || duration.isZero()) {
            duration = Duration.ofDays(30);
        }
        OffsetDateTime resolvedCompareEnd = firstNonNull(toOffset(compareEnd), resolvedStart);
        OffsetDateTime resolvedCompareStart = firstNonNull(toOffset(compareStart), resolvedCompareEnd.minus(duration));
        return new ResolvedContext(
                runId,
                resolvedModelVersionId,
                resolvedProjectId,
                resolvedAgentName,
                firstNonBlank(
                        scorecardModel == null ? null : scorecardModel.getAgentLevel(),
                        runModel == null ? null : runModel.agentLevel(),
                        inputString(input, "agentLevel", "agent_level"),
                        agentLevelFromRegistry(resolvedAgentName)
                ),
                runModel == null ? null : runModel.modelName(),
                runModel == null ? null : runModel.status(),
                scorecard.map(AgentOpsScorecard::getVerdict).orElse(runModel == null ? null : runModel.verdict()),
                startedAt,
                runModel == null ? null : runModel.durationMs(),
                resolvedStart,
                resolvedEnd,
                resolvedCompareStart,
                resolvedCompareEnd
        );
    }

    private List<ScoringSimulationResponse.MetricScoreDto> metricScores(Optional<AgentOpsScorecard> scorecard) {
        return scorecard.map(this::metricScores).orElseGet(List::of);
    }

    private String inputString(Map<String, Object> input, String... keys) {
        if (input == null || input.isEmpty()) {
            return null;
        }
        for (String key : keys) {
            Object value = input.get(key);
            if (value instanceof String text && !text.isBlank()) {
                return text.trim();
            }
        }
        return null;
    }

    private UUID inputUuid(Map<String, Object> input, String... keys) {
        String value = inputString(input, keys);
        if (value == null) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private String agentLevelFromRegistry(String agentName) {
        if (agentName == null || agentName.isBlank()) {
            return null;
        }
        return agentRegistryService.getAllAgents().stream()
                .filter(definition -> definition.name() != null && definition.name().equalsIgnoreCase(agentName))
                .map(definition -> definition.level() == null ? null : definition.level().name())
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    private List<ScoringSimulationResponse.MetricScoreDto> metricScores(AgentOpsScorecard scorecard) {
        return jsonService.read(scorecard.getMetricScores(), METRIC_SCORE_LIST, List.of());
    }

    private List<ScoringSimulationResponse.HardGateResultDto> hardGates(Optional<AgentOpsScorecard> scorecard) {
        return scorecard.map(value -> jsonService.read(value.getHardGateResults(), HARD_GATE_LIST, List.<ScoringSimulationResponse.HardGateResultDto>of()))
                .orElseGet(List::of);
    }

    private AgentEvaluationPanelResponse.BaselineComparisonRowDto comparisonRow(
            String key,
            String label,
            BigDecimal baseline,
            BigDecimal current,
            boolean lowerIsBetter,
            String source
    ) {
        BigDecimal absoluteDelta = delta(current, baseline);
        return AgentEvaluationPanelResponse.BaselineComparisonRowDto.builder()
                .metricKey(key)
                .label(label)
                .baselineValue(round(baseline))
                .currentValue(round(current))
                .absoluteDelta(round(absoluteDelta))
                .percentDelta(round(percentDelta(current, baseline)))
                .deltaDirection(direction(current, baseline, lowerIsBetter))
                .severity(deltaSeverity(current, baseline, lowerIsBetter))
                .source(source)
                .build();
    }

    private AgentEvaluationPanelResponse.SecondaryMetricDto secondary(
            String key,
            String label,
            String value,
            String unit,
            String severity,
            String source
    ) {
        return AgentEvaluationPanelResponse.SecondaryMetricDto.builder()
                .key(key)
                .label(label)
                .value(value)
                .unit(unit)
                .severity(severity)
                .source(source)
                .build();
    }

    private List<AgentEvaluationPanelResponse.RelatedEntityDto> extractEntities(
            Map<String, Object> input,
            Map<String, Object> output,
            String keyNeedle,
            String type
    ) {
        List<AgentEvaluationPanelResponse.RelatedEntityDto> rows = new ArrayList<>();
        collectEntities(input, keyNeedle, type, rows);
        collectEntities(output, keyNeedle, type, rows);
        return rows.stream()
                .filter(distinctBy(AgentEvaluationPanelResponse.RelatedEntityDto::id))
                .toList();
    }

    private void collectEntities(
            Object value,
            String keyNeedle,
            String type,
            List<AgentEvaluationPanelResponse.RelatedEntityDto> rows
    ) {
        if (value instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                String key = String.valueOf(entry.getKey()).toLowerCase(Locale.ROOT);
                if (key.contains(keyNeedle)) {
                    addEntityValue(entry.getValue(), type, key, rows);
                }
                collectEntities(entry.getValue(), keyNeedle, type, rows);
            }
        } else if (value instanceof Iterable<?> iterable) {
            for (Object item : iterable) {
                collectEntities(item, keyNeedle, type, rows);
            }
        }
    }

    private void addEntityValue(Object value, String type, String relation, List<AgentEvaluationPanelResponse.RelatedEntityDto> rows) {
        if (value == null) {
            return;
        }
        if (value instanceof Iterable<?> iterable) {
            for (Object item : iterable) {
                addEntityValue(item, type, relation, rows);
            }
            return;
        }
        String id;
        String label;
        if (value instanceof Map<?, ?> map) {
            Object rawId = firstMapValue(map, "id", "key", "code", "name");
            id = rawId == null ? String.valueOf(map.hashCode()) : String.valueOf(rawId);
            label = firstNonBlank(String.valueOf(firstMapValue(map, "title", "name", "code", "id")), id);
        } else {
            id = String.valueOf(value);
            label = id;
        }
        if (id.isBlank()) {
            return;
        }
        rows.add(AgentEvaluationPanelResponse.RelatedEntityDto.builder()
                .id(id)
                .label(label)
                .type(type)
                .status("linked")
                .relation(relation)
                .build());
    }

    private Object firstMapValue(Map<?, ?> map, String... keys) {
        for (String key : keys) {
            if (map.containsKey(key)) {
                return map.get(key);
            }
        }
        return null;
    }

    private BigDecimal approvalRate(List<AgentOpsEvaluationRunScenario> scenarios) {
        if (scenarios == null || scenarios.isEmpty()) {
            return null;
        }
        long passed = scenarios.stream().filter(scenario -> !isFailure(scenario.getVerdict()) && !isFailure(scenario.getStatus())).count();
        return BigDecimal.valueOf(passed)
                .multiply(ONE_HUNDRED)
                .divide(BigDecimal.valueOf(scenarios.size()), 2, RoundingMode.HALF_UP);
    }

    private BigDecimal findGroupValue(Map<String, BigDecimal> values, String... keys) {
        if (values == null || values.isEmpty()) {
            return null;
        }
        for (String key : keys) {
            if (key == null) {
                continue;
            }
            BigDecimal direct = values.get(normalize(key));
            if (direct != null) {
                return direct;
            }
            for (Map.Entry<String, BigDecimal> entry : values.entrySet()) {
                String normalized = normalize(entry.getKey());
                if (normalized.contains(normalize(key)) || normalize(key).contains(normalized)) {
                    return entry.getValue();
                }
            }
        }
        return null;
    }

    private BigDecimal dashboardValue(AgentMetricsDashboardResponse.KpiDto kpi) {
        return kpi == null ? null : kpi.value();
    }

    private String dataQualityStatus(RunInspectorResponse inspector, AgentMetricsDashboardResponse dashboard) {
        if (dashboard != null && dashboard.headerMeta() != null && dashboard.headerMeta().dataQualityStatus() != null) {
            return dashboard.headerMeta().dataQualityStatus();
        }
        if (inspector != null && inspector.signalQualityCheck() != null) {
            return inspector.signalQualityCheck().status();
        }
        return "partial_data";
    }

    private List<String> dataQualityWarnings(RunInspectorResponse inspector, AgentMetricsDashboardResponse dashboard) {
        List<String> warnings = new ArrayList<>();
        if (dashboard != null && dashboard.headerMeta() != null && dashboard.headerMeta().dataQualityWarnings() != null) {
            warnings.addAll(dashboard.headerMeta().dataQualityWarnings());
        }
        if (inspector == null || inspector.signalQualityCheck() == null) {
            warnings.add("Signal quality check is not available");
        }
        return warnings.stream().distinct().toList();
    }

    private String scenarioCode(AgentOpsEvaluationRunScenario scenario) {
        Map<String, Object> metadata = jsonService.read(scenario.getMetadata(), OBJECT_MAP, Map.of());
        return firstNonBlank(
                stringValue(metadata.get("scenarioCode")),
                stringValue(metadata.get("scenario_code")),
                stringValue(metadata.get("code")),
                scenario.getScenarioId() == null ? null : scenario.getScenarioId().toString()
        );
    }

    private String scenarioTitle(AgentOpsEvaluationRunScenario scenario) {
        Map<String, Object> metadata = jsonService.read(scenario.getMetadata(), OBJECT_MAP, Map.of());
        return firstNonBlank(
                stringValue(metadata.get("title")),
                stringValue(metadata.get("name")),
                scenarioCode(scenario)
        );
    }

    private String scenarioStatus(AgentOpsEvaluationRunScenario scenario) {
        return firstNonBlank(scenario.getVerdict(), scenario.getStatus(), scenario.isEscalationRequired() ? "attention" : "passed");
    }

    private String mergeScenarioAndMetricStatus(String scenarioStatus, BigDecimal metricValue) {
        if (isFailure(scenarioStatus)) {
            return "fail";
        }
        if (isWarn(scenarioStatus)) {
            return "warn";
        }
        return severityForValue(metricValue, false);
    }

    private String artifactKey(AgentEvaluationPanelResponse.ArtifactDto artifact) {
        if (artifact.id() != null) {
            return artifact.id().toString();
        }
        return firstNonBlank(artifact.uri(), artifact.name(), artifact.artifactType(), "artifact");
    }

    private BigDecimal percentDelta(BigDecimal current, BigDecimal baseline) {
        if (current == null || baseline == null || baseline.compareTo(BigDecimal.ZERO) == 0) {
            return null;
        }
        return current.subtract(baseline)
                .multiply(ONE_HUNDRED)
                .divide(baseline.abs(), 2, RoundingMode.HALF_UP);
    }

    private BigDecimal delta(BigDecimal current, BigDecimal baseline) {
        if (current == null || baseline == null) {
            return null;
        }
        return current.subtract(baseline);
    }

    private String direction(BigDecimal current, BigDecimal baseline, boolean lowerIsBetter) {
        BigDecimal diff = delta(current, baseline);
        if (diff == null || diff.abs().compareTo(BigDecimal.valueOf(0.001)) < 0) {
            return "flat";
        }
        boolean improved = lowerIsBetter ? diff.compareTo(BigDecimal.ZERO) < 0 : diff.compareTo(BigDecimal.ZERO) > 0;
        return improved ? "improved" : "degraded";
    }

    private String deltaSeverity(BigDecimal current, BigDecimal baseline, boolean lowerIsBetter) {
        String direction = direction(current, baseline, lowerIsBetter);
        if (direction.equals("improved")) {
            return "pass";
        }
        if (direction.equals("degraded")) {
            BigDecimal diff = delta(current, baseline);
            return diff != null && diff.abs().compareTo(BigDecimal.valueOf(5)) >= 0 ? "fail" : "warn";
        }
        return "neutral";
    }

    private String severityForValue(BigDecimal value, boolean lowerIsBetter) {
        if (value == null) {
            return "no_data";
        }
        if (lowerIsBetter) {
            return value.compareTo(BigDecimal.valueOf(70)) >= 0 ? "fail" : value.compareTo(BigDecimal.valueOf(35)) >= 0 ? "warn" : "pass";
        }
        return value.compareTo(BigDecimal.valueOf(85)) >= 0 ? "pass" : value.compareTo(BigDecimal.valueOf(70)) >= 0 ? "warn" : "fail";
    }

    private String statusLabel(BigDecimal value, boolean lowerIsBetter) {
        String severity = severityForValue(value, lowerIsBetter);
        return switch (severity) {
            case "pass" -> "Хорошо";
            case "warn" -> "Требует внимания";
            case "fail" -> "Высокий риск";
            default -> "Нет данных";
        };
    }

    private String kpiSeverity(
            String key,
            BigDecimal value,
            boolean lowerIsBetter,
            AgentMetricsDashboardResponse.KpiDto dashboardKpi,
            RegressionOutcome regressionRisk
    ) {
        String normalized = normalize(key);
        if ("regression_risk".equals(normalized)) {
            return regressionRisk.status();
        }
        if (value == null) {
            return dashboardKpi == null || dashboardKpi.formattedValue() == null ? "no_data" : severityForDashboard(dashboardKpi.severity());
        }
        if ("hard_gate_violations".equals(normalized) || normalized.contains("violation")) {
            return value.compareTo(BigDecimal.ZERO) > 0 ? "fail" : "pass";
        }
        return severityForValue(value, lowerIsBetter);
    }

    private String kpiStatusLabel(
            String key,
            BigDecimal value,
            boolean lowerIsBetter,
            AgentMetricsDashboardResponse.KpiDto dashboardKpi,
            RegressionOutcome regressionRisk
    ) {
        String normalized = normalize(key);
        if ("regression_risk".equals(normalized)) {
            return regressionRisk.label();
        }
        if (value == null && (dashboardKpi == null || dashboardKpi.formattedValue() == null)) {
            return "Нет данных";
        }
        if (value != null && ("hard_gate_violations".equals(normalized) || normalized.contains("violation"))) {
            return value.compareTo(BigDecimal.ZERO) > 0 ? "Высокий риск" : "Хорошо";
        }
        return value == null ? null : statusLabel(value, lowerIsBetter);
    }

    private String severityForDashboard(String severity) {
        if (severity == null) {
            return "neutral";
        }
        String normalized = normalize(severity);
        if (normalized.contains("critical") || normalized.contains("danger")) {
            return "fail";
        }
        if (normalized.contains("warn") || normalized.contains("attention")) {
            return "warn";
        }
        if (normalized.contains("good") || normalized.contains("success")) {
            return "pass";
        }
        return normalized;
    }

    private String severityForStatus(String status) {
        if (isFailure(status)) {
            return "fail";
        }
        if (isWarn(status)) {
            return "warn";
        }
        return status == null ? "no_data" : "pass";
    }

    private String statusLabelForRun(String status) {
        String normalized = normalize(status);
        return switch (normalized) {
            case "success", "succeeded", "completed", "complete", "pass", "passed" -> "Успешно";
            case "warn", "warning", "requires_attention" -> "Требует внимания";
            case "fail", "failed", "error", "cancelled", "canceled" -> "Провалено";
            case "" -> "Неизвестно";
            default -> status;
        };
    }

    private int severityRank(String severity) {
        String normalized = normalize(severity);
        if (normalized.contains("critical") || normalized.contains("block")) {
            return 0;
        }
        if (normalized.contains("high") || normalized.contains("fail")) {
            return 1;
        }
        if (normalized.contains("medium") || normalized.contains("warn") || normalized.contains("attention")) {
            return 2;
        }
        if (normalized.contains("low") || normalized.contains("pass")) {
            return 3;
        }
        return 4;
    }

    private String normalizeSeverity(String severity, String fallbackStatus) {
        if (severity != null) {
            if (isHighSeverity(severity)) {
                return "fail";
            }
            if (isWarn(severity)) {
                return "warn";
            }
            if (normalize(severity).contains("low")) {
                return "pass";
            }
            return normalize(severity);
        }
        return severityForStatus(fallbackStatus);
    }

    private String normalizeStatus(String status) {
        if (status == null) {
            return "unknown";
        }
        String normalized = normalize(status);
        if (isFailure(normalized)) {
            return "failed";
        }
        if (isWarn(normalized)) {
            return "warning";
        }
        if (normalized.contains("pass") || normalized.contains("success") || normalized.contains("ok")) {
            return "passed";
        }
        return normalized;
    }

    private boolean isBlocking(String status, String severity) {
        return isFailure(status) || isHighSeverity(severity);
    }

    private boolean isHardBlock(String action) {
        String normalized = normalize(action);
        return normalized.contains("block") || normalized.contains("fail") || normalized.contains("reject");
    }

    private boolean isFailure(String value) {
        String normalized = normalize(value);
        return normalized.contains("fail")
                || normalized.contains("error")
                || normalized.contains("block")
                || normalized.contains("critical")
                || normalized.contains("reject")
                || normalized.contains("missing");
    }

    private boolean isWarn(String value) {
        String normalized = normalize(value);
        return normalized.contains("warn")
                || normalized.contains("attention")
                || normalized.contains("medium")
                || normalized.contains("degrad");
    }

    private boolean isHighSeverity(String value) {
        String normalized = normalize(value);
        return normalized.contains("critical")
                || normalized.contains("high")
                || normalized.contains("fail")
                || normalized.contains("block");
    }

    private boolean lowerIsBetter(String key) {
        String normalized = normalize(key);
        return normalized.contains("cost")
                || normalized.contains("latency")
                || normalized.contains("risk")
                || normalized.contains("error")
                || normalized.contains("failure")
                || normalized.contains("violation")
                || normalized.contains("hallucination")
                || normalized.contains("timeout");
    }

    private String verdictTitle(String verdict, List<String> blockers) {
        if (!blockers.isEmpty() || isFailure(verdict)) {
            return "Требует внимания";
        }
        if (isWarn(verdict)) {
            return "Условное одобрение";
        }
        return "Готово";
    }

    private String verdictMessage(String verdict, List<String> blockers, RegressionOutcome regressionRisk) {
        if (!blockers.isEmpty()) {
            return "Утверждение базового прогона заблокировано до исправления подсвеченных проверок.";
        }
        if (regressionRisk.status().equals("warn")) {
            return "Проверьте регрессионные отклонения перед утверждением этого прогона как базового.";
        }
        if (isFailure(verdict)) {
            return "Текущий вердикт не проходит релизные пороги качества.";
        }
        return "Блокирующие проверки для этого прогона не найдены.";
    }

    private String labelForGroup(String key) {
        String normalized = normalize(key);
        return switch (normalized) {
            case "functional_quality", "quality", "functional" -> "Функциональное качество";
            case "reliability", "stability", "availability" -> "Надежность";
            case "security", "safety" -> "Безопасность";
            case "compliance" -> "Комплаенс";
            case "performance", "latency" -> "Производительность";
            case "cost", "efficiency" -> "Стоимость";
            case "reproducibility" -> "Воспроизводимость";
            case "coverage" -> "Покрытие";
            default -> humanize(key);
        };
    }

    private String unitFor(String key, String dashboardUnit) {
        if (dashboardUnit != null) {
            return dashboardUnit;
        }
        return switch (key) {
            case "overall_score", "functional_quality", "reliability", "security", "compliance", "performance", "cost", "reproducibility", "coverage", "regression_risk" -> "points";
            case "approval_rate" -> "%";
            default -> null;
        };
    }

    private String formatValue(String key, BigDecimal value, String unit) {
        if (value == null) {
            return null;
        }
        if (key.endsWith("_rate") || "%".equals(unit)) {
            return formatDecimal(value) + "%";
        }
        if (key.equals("overall_score")) {
            return formatDecimal(value) + " /100";
        }
        if (key.equals("regression_risk")) {
            return formatDecimal(value) + "%";
        }
        return formatDecimal(value);
    }

    private String formatDecimal(BigDecimal value) {
        return value == null ? null : round(value).stripTrailingZeros().toPlainString();
    }

    private String formatPercent(BigDecimal value) {
        return value == null ? null : formatDecimal(value) + "%";
    }

    private String formatCurrency(BigDecimal value) {
        return value == null ? null : "$" + value.setScale(4, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    private String formatInteger(Integer value) {
        return value == null ? null : String.valueOf(value);
    }

    private String formatDuration(Long durationMs) {
        if (durationMs == null) {
            return null;
        }
        if (durationMs >= 1000) {
            return BigDecimal.valueOf(durationMs)
                    .divide(BigDecimal.valueOf(1000), 2, RoundingMode.HALF_UP)
                    .stripTrailingZeros()
                    .toPlainString() + "s";
        }
        return durationMs + "ms";
    }

    private BigDecimal round(BigDecimal value) {
        return value == null ? null : value.setScale(2, RoundingMode.HALF_UP);
    }

    private OffsetDateTime toOffset(Instant instant) {
        return instant == null ? null : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private String humanize(String key) {
        if (key == null || key.isBlank()) {
            return "Неизвестно";
        }
        String value = key.replace('_', ' ').replace('-', ' ').trim();
        return value.substring(0, 1).toUpperCase(Locale.ROOT) + value.substring(1);
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private String stringValue(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private boolean sameAgent(String left, String right) {
        if (right == null || right.isBlank()) {
            return true;
        }
        return left != null && left.equalsIgnoreCase(right);
    }

    private boolean containsAny(String value, String... needles) {
        String normalized = normalize(value);
        for (String needle : needles) {
            if (normalized.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    private int safeSize(List<?> values) {
        return values == null ? 0 : values.size();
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
            if (value != null && !value.isBlank() && !"null".equalsIgnoreCase(value)) {
                return value;
            }
        }
        return null;
    }

    private <T> java.util.function.Predicate<T> distinctBy(Function<T, ?> keyExtractor) {
        Set<Object> seen = new LinkedHashSet<>();
        return value -> seen.add(keyExtractor.apply(value));
    }

    private record KpiSpec(
            String key,
            String title,
            String groupCode,
            String dashboardKey,
            boolean lowerIsBetter,
            String source
    ) {
    }

    private record HistoryBundle(
            List<AgentRunReadModel> runs,
            List<AgentOpsScorecard> scorecards
    ) {
    }

    private record ResolvedContext(
            UUID runId,
            UUID modelVersionId,
            UUID projectId,
            String agentName,
            String agentLevel,
            String modelName,
            String status,
            String verdict,
            OffsetDateTime startedAt,
            Long durationMs,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            OffsetDateTime compareStart,
            OffsetDateTime compareEnd
    ) {
    }

    private record DashboardPair(
            AgentMetricsDashboardResponse current,
            AgentMetricsDashboardResponse catalog
    ) {
    }

    private record RegressionOutcome(
            BigDecimal value,
            String status,
            String label,
            String formula,
            List<String> blockers
    ) {
    }
}
