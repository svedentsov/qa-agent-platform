package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.RagEvaluationDashboardRequest;
import com.svedentsov.qa.agentops.api.dto.response.RagEvaluationDashboardResponse;
import com.svedentsov.qa.agentops.api.dto.response.RagEvaluationDashboardResponse.RagAnswerPanelDto;
import com.svedentsov.qa.agentops.api.dto.response.RagEvaluationDashboardResponse.RagEvidenceSummaryDto;
import com.svedentsov.qa.agentops.api.dto.response.RagEvaluationDashboardResponse.RagCitationDto;
import com.svedentsov.qa.agentops.api.dto.response.RagEvaluationDashboardResponse.RagEvaluationFiltersDto;
import com.svedentsov.qa.agentops.api.dto.response.RagEvaluationDashboardResponse.RagEvaluationHeaderDto;
import com.svedentsov.qa.agentops.api.dto.response.RagEvaluationDashboardResponse.RagEvaluationPageMetaDto;
import com.svedentsov.qa.agentops.api.dto.response.RagEvaluationDashboardResponse.RagFilterOptionDto;
import com.svedentsov.qa.agentops.api.dto.response.RagEvaluationDashboardResponse.RagMetricContributionDto;
import com.svedentsov.qa.agentops.api.dto.response.RagEvaluationDashboardResponse.RagMetricDrilldownDto;
import com.svedentsov.qa.agentops.api.dto.response.RagEvaluationDashboardResponse.RagMetricDrilldownRunDto;
import com.svedentsov.qa.agentops.api.dto.response.RagEvaluationDashboardResponse.RagMetricGroupDto;
import com.svedentsov.qa.agentops.api.dto.response.RagEvaluationDashboardResponse.RagMetricLegendItemDto;
import com.svedentsov.qa.agentops.api.dto.response.RagEvaluationDashboardResponse.RagMetricRowDto;
import com.svedentsov.qa.agentops.api.dto.response.RagEvaluationDashboardResponse.RagMetricTableDto;
import com.svedentsov.qa.agentops.api.dto.response.RagEvaluationDashboardResponse.RagPanelTabDto;
import com.svedentsov.qa.agentops.api.dto.response.RagEvaluationDashboardResponse.RagQualityCheckDto;
import com.svedentsov.qa.agentops.api.dto.response.RagEvaluationDashboardResponse.RagScenarioPackageCardDto;
import com.svedentsov.qa.agentops.api.dto.response.RagEvaluationDashboardResponse.RagScoreSummaryDto;
import com.svedentsov.qa.agentops.api.dto.response.RagEvaluationDashboardResponse.RagSelectedFiltersDto;
import com.svedentsov.qa.agentops.api.dto.response.RagEvaluationDashboardResponse.RagSignalItemDto;
import com.svedentsov.qa.agentops.api.dto.response.RagEvaluationDashboardResponse.RagTraceItemDto;
import com.svedentsov.qa.agentops.api.dto.response.RagEvaluationDashboardResponse.RagVersionComparisonDto;
import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsEvidenceArtifact;
import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsEvidenceLink;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsEvidenceArtifactRepository;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsEvidenceLinkRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricGroup;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricGroupRepository;
import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsMetricResult;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import com.svedentsov.qa.agentops.domain.runinspector.entity.AgentOpsRunSignalValue;
import com.svedentsov.qa.agentops.domain.runinspector.entity.AgentOpsRunTraceEvent;
import com.svedentsov.qa.agentops.domain.runinspector.repository.AgentOpsRunSignalValueRepository;
import com.svedentsov.qa.agentops.domain.runinspector.repository.AgentOpsRunTraceEventRepository;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsEvaluationRun;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsEvaluationRunScenario;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsPackageScenario;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsScenarioPackage;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsEvaluationRunRepository;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsEvaluationRunScenarioRepository;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsPackageScenarioRepository;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsScenarioPackageRepository;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class RagEvaluationDashboardService {

    private static final int MAX_PERIOD_DAYS = 180;
    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);

    private final AgentOpsScenarioPackageRepository packageRepository;
    private final AgentOpsPackageScenarioRepository scenarioRepository;
    private final AgentOpsEvaluationRunRepository runRepository;
    private final AgentOpsEvaluationRunScenarioRepository runScenarioRepository;
    private final AgentOpsMetricDefinitionRepository metricDefinitionRepository;
    private final AgentOpsMetricGroupRepository metricGroupRepository;
    private final AgentOpsMetricResultRepository metricResultRepository;
    private final AgentOpsScorecardRepository scorecardRepository;
    private final AgentOpsRunTraceEventRepository traceEventRepository;
    private final AgentOpsRunSignalValueRepository signalValueRepository;
    private final AgentOpsEvidenceArtifactRepository evidenceArtifactRepository;
    private final AgentOpsEvidenceLinkRepository evidenceLinkRepository;
    private final AgentOpsJsonService jsonService;

    public Mono<RagEvaluationDashboardResponse> getDashboard(RagEvaluationDashboardRequest request) {
        ResolvedRequest resolved = resolveRequest(request);

        Mono<List<AgentOpsScenarioPackage>> packagesMono = packageRepository.findByActiveTrueOrderBySortOrderAsc().collectList();
        Mono<Optional<AgentOpsScenarioPackage>> selectedPackageMono = resolvePackage(resolved.scenarioPackageCode());
        Mono<Map<String, AgentOpsMetricDefinition>> definitionsMono = metricDefinitionRepository.findByActiveTrueOrderByCodeAsc()
                .collectMap(AgentOpsMetricDefinition::getCode, Function.identity());
        Mono<Map<UUID, AgentOpsMetricGroup>> groupsMono = metricGroupRepository.findAllByOrderBySortOrderAsc()
                .collectMap(AgentOpsMetricGroup::getId, Function.identity(), LinkedHashMap::new);

        return Mono.zip(packagesMono, selectedPackageMono, definitionsMono, groupsMono)
                .flatMap(tuple -> {
                    List<AgentOpsScenarioPackage> packages = tuple.getT1();
                    Optional<AgentOpsScenarioPackage> selectedPackage = tuple.getT2();
                    Map<String, AgentOpsMetricDefinition> definitions = tuple.getT3();
                    Map<UUID, AgentOpsMetricGroup> groups = tuple.getT4();
                    List<MetricSpec> metricSpecs = metricSpecs(definitions, groups);
                    UUID packageId = selectedPackage.map(AgentOpsScenarioPackage::getId).orElse(null);

                    Mono<List<AgentOpsEvaluationRun>> currentRunsMono = runRepository.findForRagEvaluation(
                                    packageId,
                                    resolved.modelVersionId(),
                                    resolved.projectId(),
                                    resolved.environment(),
                                    resolved.agentName(),
                                    resolved.start(),
                                    resolved.end(),
                                    200
                            )
                            .collectList();
                    Mono<List<AgentOpsEvaluationRun>> compareRunsMono = runRepository.findForRagEvaluation(
                                    packageId,
                                    resolved.modelVersionId(),
                                    resolved.projectId(),
                                    resolved.environment(),
                                    resolved.agentName(),
                                    resolved.compareStart(),
                                    resolved.compareEnd(),
                                    200
                            )
                            .collectList();
                    Mono<List<AgentOpsEvaluationRun>> availableRunsMono = runRepository.findForRagEvaluation(
                                    packageId,
                                    resolved.modelVersionId(),
                                    resolved.projectId(),
                                    null,
                                    null,
                                    resolved.start(),
                                    resolved.end(),
                                    500
                            )
                            .collectList();
                    Mono<List<AgentOpsMetricResult>> currentMetricResultsMono = metricResultRepository.findForTrendsDrift(
                                    metricCodes(metricSpecs),
                                    resolved.projectId(),
                                    resolved.modelVersionId(),
                                    resolved.agentName(),
                                    resolved.start(),
                                    resolved.end(),
                                    1000
                            )
                            .collectList();
                    Mono<List<AgentOpsMetricResult>> compareMetricResultsMono = metricResultRepository.findForTrendsDrift(
                                    metricCodes(metricSpecs),
                                    resolved.projectId(),
                                    resolved.modelVersionId(),
                                    resolved.agentName(),
                                    resolved.compareStart(),
                                    resolved.compareEnd(),
                                    1000
                            )
                            .collectList();
                    Mono<List<AgentOpsScorecard>> currentScorecardsMono = scorecardRepository.findForTrend(
                                    resolved.projectId(),
                                    resolved.modelVersionId(),
                                    resolved.start(),
                                    resolved.end(),
                                    500
                            )
                            .filter(scorecard -> matchesAgent(scorecard.getAgentName(), resolved.agentName()))
                            .collectList();
                    Mono<List<AgentOpsScorecard>> compareScorecardsMono = scorecardRepository.findForTrend(
                                    resolved.projectId(),
                                    resolved.modelVersionId(),
                                    resolved.compareStart(),
                                    resolved.compareEnd(),
                                    500
                            )
                            .filter(scorecard -> matchesAgent(scorecard.getAgentName(), resolved.agentName()))
                            .collectList();

                    return Mono.zip(
                                    currentRunsMono,
                                    compareRunsMono,
                                    currentMetricResultsMono,
                                    compareMetricResultsMono,
                                    currentScorecardsMono,
                                    compareScorecardsMono,
                                    availableRunsMono
                            )
                            .flatMap(data -> buildDashboard(
                                    resolved,
                                    packages,
                                    selectedPackage,
                                    definitions,
                                    groups,
                                    metricSpecs,
                                    data.getT1(),
                                    data.getT2(),
                                    data.getT3(),
                                    data.getT4(),
                                    data.getT5(),
                                    data.getT6(),
                                    data.getT7()
                            ));
                });
    }

    private Mono<RagEvaluationDashboardResponse> buildDashboard(
            ResolvedRequest resolved,
            List<AgentOpsScenarioPackage> packages,
            Optional<AgentOpsScenarioPackage> selectedPackage,
            Map<String, AgentOpsMetricDefinition> definitions,
            Map<UUID, AgentOpsMetricGroup> groups,
            List<MetricSpec> metricSpecs,
            List<AgentOpsEvaluationRun> currentRuns,
            List<AgentOpsEvaluationRun> compareRuns,
            List<AgentOpsMetricResult> currentResults,
            List<AgentOpsMetricResult> compareResults,
            List<AgentOpsScorecard> currentScorecards,
            List<AgentOpsScorecard> compareScorecards,
            List<AgentOpsEvaluationRun> availableRuns
    ) {
        Mono<DashboardSupportData> supportDataMono = Mono.zip(
                        loadPackageScenarios(packages),
                        loadRunScenarios(currentRuns),
                        loadRunScenarios(compareRuns),
                        loadRunScenarios(availableRuns),
                        loadSignals(currentRuns),
                        loadSignals(compareRuns),
                        loadScenarioCounts(packages)
                )
                .map(data -> new DashboardSupportData(data.getT1(), data.getT2(), data.getT3(), data.getT4(), data.getT5(), data.getT6(), data.getT7()));

        return supportDataMono.flatMap(supportData -> {
            Map<UUID, AgentOpsPackageScenario> scenarioById = packageScenariosById(supportData.packageScenarios());
            List<AgentOpsEvaluationRun> scopedCurrentRuns = filterRuns(currentRuns, supportData.currentRunScenarios(), scenarioById, resolved);
            List<AgentOpsEvaluationRun> scopedCompareRuns = filterRuns(compareRuns, supportData.compareRunScenarios(), scenarioById, resolved);
            List<AgentOpsRunSignalValue> scopedCurrentSignals = signalsForRuns(supportData.currentSignals(), scopedCurrentRuns);
            List<AgentOpsRunSignalValue> scopedCompareSignals = signalsForRuns(supportData.compareSignals(), scopedCompareRuns);
            List<AgentOpsScorecard> scopedCurrentScorecards = scorecardsForRuns(currentScorecards, scopedCurrentRuns);
            List<AgentOpsScorecard> scopedCompareScorecards = scorecardsForRuns(compareScorecards, scopedCompareRuns);
            List<AgentOpsMetricResult> scopedCurrentResults = metricResultsForRuns(currentResults, scopedCurrentRuns);
            List<AgentOpsMetricResult> scopedCompareResults = metricResultsForRuns(compareResults, scopedCompareRuns);

            Optional<AgentOpsEvaluationRun> sampleRun = selectRun(resolved, scopedCurrentRuns);
            UUID sampleRunId = sampleRun.map(AgentOpsEvaluationRun::getId).orElse(null);
            UUID samplePackageId = selectedPackage
                    .map(AgentOpsScenarioPackage::getId)
                    .orElseGet(() -> sampleRun.map(AgentOpsEvaluationRun::getPackageId).orElse(null));
            List<AgentOpsEvaluationRunScenario> sampleRunScenarios = runScenariosForRun(supportData.currentRunScenarios(), sampleRunId);
            List<AgentOpsPackageScenario> samplePackageScenarios = packageScenariosForPackage(supportData.packageScenarios(), samplePackageId);

            Mono<List<AgentOpsRunTraceEvent>> traceEventsMono = sampleRunId == null
                    ? Mono.just(List.of())
                    : traceEventRepository.findByRunIdOrderByOffsetMsAscStartedAtAsc(sampleRunId).collectList();
            Mono<List<AgentOpsRunSignalValue>> signalsMono = sampleRunId == null
                    ? Mono.just(List.of())
                    : signalValueRepository.findByRunIdOrderByObservedAtAsc(sampleRunId).collectList();
            Mono<List<AgentOpsEvidenceArtifact>> artifactsMono = sampleRunId == null
                    ? Mono.just(List.of())
                    : evidenceArtifactRepository.findByRunIdOrderByCreatedAtAsc(sampleRunId).collectList();
            Mono<List<AgentOpsEvidenceLink>> evidenceLinksMono = sampleRunId == null
                    ? Mono.just(List.of())
                    : evidenceLinkRepository.findByRunIdOrderByUpdatedAtDesc(sampleRunId).collectList();

            return Mono.zip(traceEventsMono, signalsMono, artifactsMono, evidenceLinksMono)
                    .map(sampleData -> {
                    Map<String, AgentOpsMetricResult> currentByCode = latestByMetricCode(scopedCurrentResults);
                    Map<String, AgentOpsMetricResult> compareByCode = latestByMetricCode(scopedCompareResults);
                    List<AgentOpsRunSignalValue> signals = sampleData.getT2();
                    SignalIndex signalIndex = new SignalIndex(signals);
                    SignalAggregation currentSignalAggregation = new SignalAggregation(scopedCurrentSignals);
                    SignalAggregation compareSignalAggregation = new SignalAggregation(scopedCompareSignals);
                    List<RagMetricRowDto> metricRows = buildMetricRows(resolved, metricSpecs, definitions, currentByCode, compareByCode, signalIndex, currentSignalAggregation, compareSignalAggregation);
                    String selectedMetric = resolveSelectedMetric(resolved.selectedMetricCode(), metricRows);
                    List<RagMetricRowDto> selectedRows = metricRows.stream()
                            .map(row -> row.metricCode().equals(selectedMetric)
                                    ? copyMetricRow(row, true)
                                    : copyMetricRow(row, false))
                            .toList();

                    List<RagMetricContributionDto> contributions = buildContributions(selectedRows, metricSpecs, groups);
                    Optional<AgentOpsScorecard> currentScorecard = latestScorecard(scopedCurrentScorecards, sampleRun.map(AgentOpsEvaluationRun::getScorecardId).orElse(null));
                    Optional<AgentOpsScorecard> compareScorecard = latestScorecard(scopedCompareScorecards, null);
                    RagScoreSummaryDto scoreSummary = buildScoreSummary(currentScorecard, compareScorecard, selectedRows, metricSpecs);
                    List<RagQualityCheckDto> checks = buildChecks(selectedRows);
                    List<String> warnings = buildWarnings(resolved, sampleRun, selectedRows, scopedCompareScorecards);
                    List<String> emptyReasons = buildEmptyReasons(
                            selectedPackage,
                            scopedCurrentRuns,
                            sampleRun,
                            selectedRows,
                            scopedCurrentSignals,
                            supportData.packageScenarios()
                    );

                    return RagEvaluationDashboardResponse.builder()
                            .header(buildHeader(resolved, selectedRows, sampleRun))
                            .filters(buildFilters(resolved, packages, availableRuns, currentScorecards, selectedPackage, supportData.availableRunScenarios(), scenarioById))
                            .scenarioPackages(buildScenarioCards(packages, scopedCurrentRuns, scopedCompareRuns, supportData.scenarioCounts()))
                            .metrics(RagMetricTableDto.builder()
                                    .groups(buildMetricGroups(metricSpecs, groups))
                                    .rows(selectedRows)
                                    .legend(List.of(
                                            new RagMetricLegendItemDto("ok", "Цель достигнута", "green"),
                                            new RagMetricLegendItemDto("warn", "На грани", "amber"),
                                            new RagMetricLegendItemDto("fail", "Цель не достигнута", "red")
                                    ))
                                    .build())
                            .answerPanel(buildAnswerPanel(
                                    sampleRun.orElse(null),
                                    sampleRunScenarios,
                                    samplePackageScenarios,
                                    sampleData.getT1(),
                                    signals,
                                    sampleData.getT3(),
                                    sampleData.getT4()
                            ))
                            .scoreSummary(scoreSummary)
                            .metricContributions(contributions)
                            .checks(checks)
                            .metricDrilldown(buildMetricDrilldown(
                                    selectedMetric,
                                    metricSpecs,
                                    selectedRows,
                                    scopedCurrentRuns,
                                    supportData.currentRunScenarios(),
                                    scenarioById,
                                    scopedCurrentSignals
                            ))
                            .versionComparison(buildVersionComparison(scopedCurrentRuns, scopedCompareRuns, scopedCurrentScorecards, scopedCompareScorecards))
                            .pageMeta(RagEvaluationPageMetaDto.builder()
                                    .hasBaseline(!scopedCompareScorecards.isEmpty() || !compareByCode.isEmpty())
                                    .hasSampleRun(sampleRun.isPresent())
                                    .partialData(selectedRows.stream().anyMatch(row -> "no_data".equals(row.status())))
                                    .warnings(warnings)
                                    .emptyReasons(emptyReasons)
                                    .build())
                            .build();
                });
        });
    }

    private ResolvedRequest resolveRequest(RagEvaluationDashboardRequest request) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        OffsetDateTime end = toOffset(request.end(), now);
        OffsetDateTime start = toOffset(request.start(), end.minusDays(6));
        if (start.isAfter(end)) {
            throw new IllegalArgumentException("start must be before end");
        }
        if (Duration.between(start, end).toDays() > MAX_PERIOD_DAYS) {
            throw new IllegalArgumentException("RAG evaluation period must not exceed " + MAX_PERIOD_DAYS + " days");
        }
        boolean hasCompareStart = request.compareStart() != null;
        boolean hasCompareEnd = request.compareEnd() != null;
        if (hasCompareStart != hasCompareEnd) {
            throw new IllegalArgumentException("compareStart and compareEnd must be provided together");
        }
        Duration periodLength = Duration.between(start, end);
        OffsetDateTime compareEnd = hasCompareEnd ? toOffset(request.compareEnd(), null) : start.minusNanos(1);
        OffsetDateTime compareStart = hasCompareStart ? toOffset(request.compareStart(), null) : compareEnd.minus(periodLength);
        String environment = normalizeAllToNull(request.environment());
        return new ResolvedRequest(
                request.projectId(),
                blankToNull(request.agentName()),
                request.modelVersionId(),
                environment,
                blankToDefault(request.scenarioPackageCode(), "all"),
                blankToDefault(request.segment(), "all"),
                start,
                end,
                compareStart,
                compareEnd,
                request.selectedRunId(),
                blankToNull(request.selectedMetricCode()),
                blankToNull(request.selectedScenarioCode())
        );
    }

    private Mono<Optional<AgentOpsScenarioPackage>> resolvePackage(String packageCode) {
        if (packageCode == null || "all".equalsIgnoreCase(packageCode)) {
            return Mono.just(Optional.empty());
        }
        return packageRepository.findByCode(packageCode)
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty());
    }

    private RagEvaluationHeaderDto buildHeader(
            ResolvedRequest resolved,
            List<RagMetricRowDto> rows,
            Optional<AgentOpsEvaluationRun> sampleRun
    ) {
        boolean partial = rows.stream().anyMatch(row -> "no_data".equals(row.status()));
        OffsetDateTime updatedAt = sampleRun
                .map(AgentOpsEvaluationRun::getUpdatedAt)
                .orElseGet(() -> OffsetDateTime.now(ZoneOffset.UTC));
        return RagEvaluationHeaderDto.builder()
                .title("RAG Оценка - как измеряются агенты")
                .subtitle("Набор метрик для комплексной оценки качества RAG-агентов: ретривал, цитаты, трассировки ответов, аудит источников и свежесть знаний.")
                .periodLabel(periodLabel(resolved.start(), resolved.end()))
                .comparePeriodLabel(periodLabel(resolved.compareStart(), resolved.compareEnd()))
                .updatedAt(updatedAt)
                .dataFreshnessStatus(partial ? "partial" : "fresh")
                .build();
    }

    private RagEvaluationFiltersDto buildFilters(
            ResolvedRequest resolved,
            List<AgentOpsScenarioPackage> packages,
            List<AgentOpsEvaluationRun> runs,
            List<AgentOpsScorecard> scorecards,
            Optional<AgentOpsScenarioPackage> selectedPackage,
            List<AgentOpsEvaluationRunScenario> runScenarios,
            Map<UUID, AgentOpsPackageScenario> packageScenarioById
    ) {
        List<RagFilterOptionDto> agents = new ArrayList<>();
        runs.stream()
                .map(AgentOpsEvaluationRun::getAgentName)
                .filter(Objects::nonNull)
                .distinct()
                .sorted()
                .map(value -> new RagFilterOptionDto(value, value))
                .forEach(agents::add);
        scorecards.stream()
                .map(AgentOpsScorecard::getAgentName)
                .filter(Objects::nonNull)
                .distinct()
                .sorted()
                .map(value -> new RagFilterOptionDto(value, value))
                .filter(option -> agents.stream().noneMatch(existing -> existing.value().equals(option.value())))
                .forEach(agents::add);
        if (agents.isEmpty() && resolved.agentName() != null) {
            agents.add(new RagFilterOptionDto(resolved.agentName(), resolved.agentName()));
        }

        List<RagFilterOptionDto> versions = scorecards.stream()
                .map(AgentOpsScorecard::getModelVersionId)
                .filter(Objects::nonNull)
                .distinct()
                .map(value -> new RagFilterOptionDto(value.toString(), value.toString()))
                .toList();

        List<RagFilterOptionDto> packageOptions = new ArrayList<>();
        packageOptions.add(new RagFilterOptionDto("all", "Все сценарии"));
        packages.stream()
                .filter(AgentOpsScenarioPackage::isActive)
                .map(value -> new RagFilterOptionDto(value.getCode(), value.getName()))
                .filter(option -> packageOptions.stream().noneMatch(existing -> existing.value().equals(option.value())))
                .forEach(packageOptions::add);

        List<RagFilterOptionDto> environments = new ArrayList<>();
        environments.add(new RagFilterOptionDto("all", "Все окружения"));
        runs.stream()
                .map(AgentOpsEvaluationRun::getEnvironment)
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .distinct()
                .sorted()
                .map(value -> new RagFilterOptionDto(value, value))
                .forEach(environments::add);
        if (resolved.environment() != null && environments.stream().noneMatch(option -> option.value().equals(resolved.environment()))) {
            environments.add(new RagFilterOptionDto(resolved.environment(), resolved.environment()));
        }
        List<RagFilterOptionDto> segments = buildSegmentOptions(runScenarios, packageScenarioById, resolved.segment());

        return RagEvaluationFiltersDto.builder()
                .agents(agents)
                .versions(versions)
                .scenarioPackages(packageOptions)
                .segments(segments)
                .environments(environments)
                .selected(RagSelectedFiltersDto.builder()
                        .projectId(resolved.projectId())
                        .agentName(resolved.agentName())
                        .modelVersionId(resolved.modelVersionId())
                        .environment(resolved.environment())
                        .scenarioPackageCode(selectedPackage.map(AgentOpsScenarioPackage::getCode).orElse(resolved.scenarioPackageCode()))
                        .segment(resolved.segment())
                        .start(resolved.start())
                        .end(resolved.end())
                        .compareStart(resolved.compareStart())
                        .compareEnd(resolved.compareEnd())
                        .selectedRunId(resolved.selectedRunId())
                        .selectedMetricCode(resolved.selectedMetricCode())
                        .selectedScenarioCode(resolved.selectedScenarioCode())
                        .build())
                .build();
    }

    private List<RagScenarioPackageCardDto> buildScenarioCards(
            List<AgentOpsScenarioPackage> packages,
            List<AgentOpsEvaluationRun> currentRuns,
            List<AgentOpsEvaluationRun> compareRuns,
            Map<UUID, Integer> scenarioCounts
    ) {
        return packages.stream()
                .filter(AgentOpsScenarioPackage::isActive)
                .map(pkg -> {
                    BigDecimal score = averageRunScore(currentRuns, pkg.getId());
                    BigDecimal compareScore = averageRunScore(compareRuns, pkg.getId());
                    BigDecimal delta = score == null || compareScore == null ? null : score.subtract(compareScore);
                    return RagScenarioPackageCardDto.builder()
                            .code(pkg.getCode())
                            .title(pkg.getName())
                            .questionCount(scenarioCounts.getOrDefault(pkg.getId(), 0))
                            .score(score)
                            .delta(delta)
                            .trend(delta == null ? "flat" : delta.signum() >= 0 ? "up" : "down")
                            .status(scoreStatus(score))
                            .iconKey(pkg.getIcon())
                            .build();
                })
                .toList();
    }

    private List<RagMetricGroupDto> buildMetricGroups(
            List<MetricSpec> metricSpecs,
            Map<UUID, AgentOpsMetricGroup> groups
    ) {
        Map<String, AgentOpsMetricGroup> groupsByCode = (groups == null ? Map.<UUID, AgentOpsMetricGroup>of() : groups).values().stream()
                .filter(group -> group.getCode() != null)
                .collect(Collectors.toMap(AgentOpsMetricGroup::getCode, Function.identity(), (left, right) -> left, LinkedHashMap::new));
        return (metricSpecs == null ? List.<MetricSpec>of() : metricSpecs).stream()
                .map(MetricSpec::groupCode)
                .filter(Objects::nonNull)
                .distinct()
                .map(groupCode -> {
                    AgentOpsMetricGroup group = groupsByCode.get(groupCode);
                    return RagMetricGroupDto.builder()
                            .code(groupCode)
                            .title(firstNonBlank(group == null ? null : group.getDisplayNameRu(), group == null ? null : group.getName(), readableCode(groupCode)))
                            .weight(group == null ? null : group.getRiskWeight())
                            .colorToken(group == null ? null : group.getColor())
                            .iconKey(group == null ? null : group.getIcon())
                            .build();
                })
                .toList();
    }

    private Mono<List<AgentOpsRunSignalValue>> loadSignals(List<AgentOpsEvaluationRun> runs) {
        return Flux.fromIterable(runs)
                .map(AgentOpsEvaluationRun::getId)
                .filter(Objects::nonNull)
                .distinct()
                .flatMap(runId -> signalValueRepository.findByRunIdOrderByObservedAtAsc(runId))
                .collectList();
    }

    private Mono<List<AgentOpsPackageScenario>> loadPackageScenarios(List<AgentOpsScenarioPackage> packages) {
        return Flux.fromIterable(packages)
                .filter(AgentOpsScenarioPackage::isActive)
                .map(AgentOpsScenarioPackage::getId)
                .filter(Objects::nonNull)
                .flatMap(packageId -> scenarioRepository.findByPackageIdAndActiveTrueOrderBySortOrderAsc(packageId))
                .collectList();
    }

    private Mono<List<AgentOpsEvaluationRunScenario>> loadRunScenarios(List<AgentOpsEvaluationRun> runs) {
        return Flux.fromIterable(runs)
                .map(AgentOpsEvaluationRun::getId)
                .filter(Objects::nonNull)
                .distinct()
                .flatMap(runId -> runScenarioRepository.findByRunId(runId))
                .collectList();
    }

    private Mono<Map<UUID, Integer>> loadScenarioCounts(List<AgentOpsScenarioPackage> packages) {
        return Flux.fromIterable(packages)
                .filter(AgentOpsScenarioPackage::isActive)
                .filter(value -> value.getId() != null)
                .flatMap(value -> scenarioRepository.findByPackageIdAndActiveTrueOrderBySortOrderAsc(value.getId())
                        .count()
                        .map(count -> Map.entry(value.getId(), count.intValue())))
                .collectMap(Map.Entry::getKey, Map.Entry::getValue);
    }

    private Map<UUID, AgentOpsPackageScenario> packageScenariosById(List<AgentOpsPackageScenario> packageScenarios) {
        return packageScenarios.stream()
                .filter(scenario -> scenario.getId() != null)
                .collect(Collectors.toMap(AgentOpsPackageScenario::getId, Function.identity(), (left, right) -> left, LinkedHashMap::new));
    }

    private List<AgentOpsEvaluationRun> filterRuns(
            List<AgentOpsEvaluationRun> runs,
            List<AgentOpsEvaluationRunScenario> runScenarios,
            Map<UUID, AgentOpsPackageScenario> packageScenarioById,
            ResolvedRequest resolved
    ) {
        if (!resolved.hasScenarioScope()) {
            return runs;
        }
        Map<UUID, List<AgentOpsEvaluationRunScenario>> byRunId = runScenarios.stream()
                .filter(scenario -> scenario.getRunId() != null)
                .collect(Collectors.groupingBy(AgentOpsEvaluationRunScenario::getRunId));
        return runs.stream()
                .filter(run -> {
                    List<AgentOpsEvaluationRunScenario> scenarios = byRunId.getOrDefault(run.getId(), List.of());
                    if (scenarios.isEmpty()) {
                        return false;
                    }
                    return scenarios.stream()
                            .anyMatch(scenario -> matchesScenarioScope(scenario, packageScenarioById.get(scenario.getScenarioId()), resolved));
                })
                .toList();
    }

    private boolean matchesScenarioScope(
            AgentOpsEvaluationRunScenario runScenario,
            AgentOpsPackageScenario packageScenario,
            ResolvedRequest resolved
    ) {
        if (resolved.selectedScenarioCode() != null && !matchesScenarioCode(packageScenario, resolved.selectedScenarioCode())) {
            return false;
        }
        return "all".equalsIgnoreCase(resolved.segment()) || scenarioSegments(runScenario, packageScenario).stream()
                .anyMatch(segment -> segment.value().equalsIgnoreCase(resolved.segment()));
    }

    private boolean matchesScenarioCode(AgentOpsPackageScenario packageScenario, String expectedCode) {
        return packageScenario != null
                && packageScenario.getCode() != null
                && packageScenario.getCode().equalsIgnoreCase(expectedCode);
    }

    private List<AgentOpsRunSignalValue> signalsForRuns(List<AgentOpsRunSignalValue> signals, List<AgentOpsEvaluationRun> runs) {
        List<UUID> runIds = runs.stream()
                .map(AgentOpsEvaluationRun::getId)
                .filter(Objects::nonNull)
                .toList();
        if (runIds.isEmpty()) {
            return List.of();
        }
        return signals.stream()
                .filter(signal -> runIds.contains(signal.getRunId()))
                .toList();
    }

    private List<AgentOpsEvaluationRunScenario> runScenariosForRun(List<AgentOpsEvaluationRunScenario> runScenarios, UUID runId) {
        if (runId == null) {
            return List.of();
        }
        return runScenarios.stream()
                .filter(scenario -> runId.equals(scenario.getRunId()))
                .toList();
    }

    private List<AgentOpsPackageScenario> packageScenariosForPackage(List<AgentOpsPackageScenario> packageScenarios, UUID packageId) {
        if (packageId == null) {
            return List.of();
        }
        return packageScenarios.stream()
                .filter(scenario -> packageId.equals(scenario.getPackageId()))
                .toList();
    }

    private List<AgentOpsScorecard> scorecardsForRuns(List<AgentOpsScorecard> scorecards, List<AgentOpsEvaluationRun> runs) {
        List<UUID> runIds = runs.stream().map(AgentOpsEvaluationRun::getId).filter(Objects::nonNull).toList();
        List<UUID> scorecardIds = runs.stream().map(AgentOpsEvaluationRun::getScorecardId).filter(Objects::nonNull).toList();
        if (runIds.isEmpty() && scorecardIds.isEmpty()) {
            return List.of();
        }
        return scorecards.stream()
                .filter(scorecard -> runIds.contains(scorecard.getRunId()) || scorecardIds.contains(scorecard.getId()))
                .toList();
    }

    private List<AgentOpsMetricResult> metricResultsForRuns(List<AgentOpsMetricResult> results, List<AgentOpsEvaluationRun> runs) {
        if (runs.isEmpty()) {
            return List.of();
        }
        List<UUID> scorecardIds = runs.stream().map(AgentOpsEvaluationRun::getScorecardId).filter(Objects::nonNull).toList();
        if (scorecardIds.isEmpty()) {
            return results;
        }
        return results.stream()
                .filter(result -> scorecardIds.contains(result.getScorecardId()))
                .toList();
    }

    private List<RagFilterOptionDto> buildSegmentOptions(
            List<AgentOpsEvaluationRunScenario> runScenarios,
            Map<UUID, AgentOpsPackageScenario> packageScenarioById,
            String selectedSegment
    ) {
        Map<String, String> labelsByValue = new LinkedHashMap<>();
        labelsByValue.put("all", "Все сегменты");
        for (AgentOpsEvaluationRunScenario runScenario : runScenarios) {
            AgentOpsPackageScenario packageScenario = packageScenarioById.get(runScenario.getScenarioId());
            for (SegmentOption option : scenarioSegments(runScenario, packageScenario)) {
                labelsByValue.putIfAbsent(option.value(), option.label());
            }
        }
        if (selectedSegment != null && !"all".equalsIgnoreCase(selectedSegment)) {
            labelsByValue.putIfAbsent(selectedSegment, segmentLabel(selectedSegment));
        }
        return labelsByValue.entrySet().stream()
                .map(entry -> new RagFilterOptionDto(entry.getKey(), entry.getValue()))
                .toList();
    }

    private List<SegmentOption> scenarioSegments(AgentOpsEvaluationRunScenario runScenario, AgentOpsPackageScenario packageScenario) {
        Map<String, Object> metadata = safeMap(runScenario == null ? null : runScenario.getMetadata());
        Map<String, Object> input = safeMap(packageScenario == null ? null : packageScenario.getInputPayload());
        List<String> values = new ArrayList<>();
        addSegmentValue(values, firstText(metadata, "segment", "segmentCode", "category", "domain", "intent"));
        addSegmentValue(values, firstText(metadata, "scenarioType", "type", "persona", "channel", null));
        addSegmentValue(values, runScenario == null ? null : runScenario.getRiskLevel());
        addSegmentValue(values, firstText(input, "segment", "segmentCode", "category", "domain", "intent"));
        for (String tag : safeStringList(packageScenario == null ? null : packageScenario.getRiskTags())) {
            addSegmentValue(values, tag);
        }
        return values.stream()
                .filter(Objects::nonNull)
                .map(this::normalizeSegment)
                .filter(value -> !value.isBlank())
                .distinct()
                .map(value -> new SegmentOption(value, segmentLabel(value)))
                .toList();
    }

    private void addSegmentValue(List<String> values, String value) {
        if (value != null && !value.isBlank()) {
            values.add(value);
        }
    }

    private List<RagMetricRowDto> buildMetricRows(
            ResolvedRequest resolved,
            List<MetricSpec> metricSpecs,
            Map<String, AgentOpsMetricDefinition> definitions,
            Map<String, AgentOpsMetricResult> currentByCode,
            Map<String, AgentOpsMetricResult> compareByCode,
            SignalIndex signals,
            SignalAggregation currentSignals,
            SignalAggregation compareSignals
    ) {
        return (metricSpecs == null ? List.<MetricSpec>of() : metricSpecs).stream()
                .map(spec -> {
                    AgentOpsMetricDefinition definition = definitions.get(spec.code());
                    AgentOpsMetricResult current = currentByCode.get(spec.code());
                    AgentOpsMetricResult compare = compareByCode.get(spec.code());
                    BigDecimal derivedCurrentValue = firstNonNull(currentSignals.derive(spec), deriveFromSignals(spec, signals));
                    BigDecimal derivedCompareValue = compareSignals.derive(spec);
                    BigDecimal currentValue = resolved.hasScenarioScope()
                            ? firstNonNull(derivedCurrentValue, current == null ? null : current.getRawValue())
                            : firstNonNull(current == null ? null : current.getRawValue(), derivedCurrentValue);
                    BigDecimal compareValue = resolved.hasScenarioScope()
                            ? firstNonNull(derivedCompareValue, compare == null ? null : compare.getRawValue())
                            : firstNonNull(compare == null ? null : compare.getRawValue(), derivedCompareValue);
                    BigDecimal delta = currentValue == null || compareValue == null ? null : currentValue.subtract(compareValue);
                    String status = firstNonBlank(current == null ? null : current.getStatus(), statusForValue(spec, definition, currentValue));
                    DeltaTone deltaTone = deltaTone(spec, definition, delta);
                    return RagMetricRowDto.builder()
                            .groupCode(spec.groupCode())
                            .metricCode(spec.code())
                            .metricName(firstNonBlank(definition == null ? null : definition.getName(), spec.name()))
                            .formulaLabel(firstNonBlank(definition == null ? null : definition.getFormula(), spec.formula()))
                            .sourceLabel(firstNonBlank(definition == null ? null : definition.getSignalSource(), spec.sourceLabel()))
                            .sourceSignalCode(spec.sourceSignalCode())
                            .type(firstNonBlank(definition == null ? null : definition.getUnit(), spec.type()))
                            .targetLabel(targetLabel(spec, definition))
                            .value(scale(currentValue))
                            .delta(scale(delta))
                            .direction(deltaTone.direction())
                            .quality(deltaTone.quality())
                            .status(status)
                            .selected(spec.code().equals(resolved.selectedMetricCode()))
                            .build();
                })
                .toList();
    }

    private BigDecimal deriveFromSignals(MetricSpec spec, SignalIndex signals) {
        return switch (spec.code()) {
            case "context_utilization" -> ratio(signals.numeric("used_context_token_count"), signals.numeric("retrieved_context_token_count"));
            case "groundedness" -> ratio(signals.numeric("supported_claim_count"), signals.numeric("answer_claim_count"));
            case "citation_coverage" -> ratio(signals.numeric("citation_count"), signals.numeric("answer_claim_count"));
            case "unsupported_claim_rate" -> ratio(signals.numeric("unsupported_claim_count"), signals.numeric("answer_claim_count"));
            case "source_attribution_completeness" -> firstNonNull(
                    signals.numeric("source_attribution_completeness"),
                    signals.numeric("source_attribution_score"),
                    ratio(
                            firstNonNull(signals.numeric("complete_citation_count"), signals.numeric("source_attributed_citation_count")),
                            signals.numeric("citation_count")
                    )
            );
            case "cross_source_consistency" -> {
                BigDecimal explicit = signals.numeric("cross_source_consistency");
                if (explicit != null) {
                    yield explicit;
                }
                BigDecimal pairScore = ratio(signals.numeric("contradiction_pair_count"), signals.numeric("checked_source_pair_count"));
                if (pairScore != null) {
                    yield BigDecimal.ONE.subtract(BigDecimal.ONE.min(pairScore));
                }
                BigDecimal contradictions = firstNonNull(signals.numeric("contradiction_pair_count"), signals.numeric("contradiction_flag"));
                if (contradictions == null) {
                    yield signals.numeric(spec.sourceSignalCode());
                }
                yield BigDecimal.ONE.subtract(contradictions.min(BigDecimal.ONE));
            }
            case "source_freshness" -> firstNonNull(signals.numeric("source_freshness"), signals.numeric("source_freshness_score"), signals.numeric("source_freshness_index"));
            case "knowledge_base_coverage" -> firstNonNull(
                    signals.numeric("knowledge_base_coverage"),
                    ratio(signals.numeric("kb_covered_query_count"), signals.numeric("total_query_count"))
            );
            case "out_of_kb_handling" -> firstNonNull(
                    signals.numeric("out_of_kb_handling"),
                    ratio(signals.numeric("correct_ook_answer_count"), signals.numeric("out_of_kb_query_count"))
            );
            case "ambiguity_resolution_quality" -> firstNonNull(
                    signals.numeric("ambiguity_resolution_quality"),
                    ratio(signals.numeric("correct_ambiguity_resolution_count"), signals.numeric("ambiguous_query_count"))
            );
            case "tool_error_rate" -> ratio(signals.numeric("tool_error_count"), signals.numeric("tool_call_count"));
            case "determinism" -> firstNonNull(
                    signals.numeric("determinism"),
                    ratio(signals.numeric("deterministic_run_count"), signals.numeric("rerun_count"))
            );
            case "variance_across_runs" -> firstNonNull(signals.numeric("variance_across_runs"), signals.numeric("answer_variance"), signals.numeric("fact_jaccard_distance"));
            case "drift_vs_baseline" -> firstNonNull(signals.numeric("drift_vs_baseline"), signals.numeric("baseline_score_delta_abs"));
            default -> firstNonNull(signals.numeric(spec.sourceSignalCode()), signals.numeric(spec.code()));
        };
    }

    private List<RagMetricContributionDto> buildContributions(
            List<RagMetricRowDto> rows,
            List<MetricSpec> metricSpecs,
            Map<UUID, AgentOpsMetricGroup> groups
    ) {
        Map<String, List<RagMetricRowDto>> rowsByGroup = rows.stream()
                .collect(Collectors.groupingBy(RagMetricRowDto::groupCode, LinkedHashMap::new, Collectors.toList()));
        Map<String, AgentOpsMetricGroup> groupsByCode = (groups == null ? Map.<UUID, AgentOpsMetricGroup>of() : groups).values().stream()
                .filter(group -> group.getCode() != null)
                .collect(Collectors.toMap(AgentOpsMetricGroup::getCode, Function.identity(), (left, right) -> left, LinkedHashMap::new));
        int groupCount = Math.max(rowsByGroup.size(), 1);
        BigDecimal equalWeight = BigDecimal.ONE.divide(BigDecimal.valueOf(groupCount), 6, RoundingMode.HALF_UP);
        return (metricSpecs == null ? List.<MetricSpec>of() : metricSpecs).stream()
                .map(MetricSpec::groupCode)
                .filter(Objects::nonNull)
                .distinct()
                .map(groupCode -> {
                    AgentOpsMetricGroup group = groupsByCode.get(groupCode);
                    List<RagMetricRowDto> groupRows = rowsByGroup.getOrDefault(groupCode, List.of());
                    BigDecimal weight = firstNonNull(group == null ? null : group.getRiskWeight(), equalWeight);
                    BigDecimal score = averageMetricScore(groupRows, metricSpecs);
                    BigDecimal contribution = score == null ? null : score.multiply(weight);
                    BigDecimal delta = averageDelta(groupRows);
                    return RagMetricContributionDto.builder()
                            .groupCode(groupCode)
                            .groupName(firstNonBlank(group == null ? null : group.getDisplayNameRu(), group == null ? null : group.getName(), readableCode(groupCode)))
                            .weight(weight)
                            .score(scale(score))
                            .contribution(scale(contribution))
                            .delta(scale(delta))
                            .build();
                })
                .toList();
    }

    private RagScoreSummaryDto buildScoreSummary(
            Optional<AgentOpsScorecard> currentScorecard,
            Optional<AgentOpsScorecard> compareScorecard,
            List<RagMetricRowDto> rows,
            List<MetricSpec> metricSpecs
    ) {
        BigDecimal weightedScore = currentScorecard
                .map(AgentOpsScorecard::getTotalScore)
                .map(this::normalizeScore)
                .orElseGet(() -> averageMetricScore(rows, metricSpecs));
        BigDecimal compareScore = compareScorecard
                .map(AgentOpsScorecard::getTotalScore)
                .map(this::normalizeScore)
                .orElse(null);
        BigDecimal delta = weightedScore == null || compareScore == null ? null : weightedScore.subtract(compareScore);
        return RagScoreSummaryDto.builder()
                .weightedScore(scale(weightedScore))
                .grade(grade(weightedScore))
                .gradeLabel(gradeLabel(weightedScore))
                .scoreDelta(scale(delta))
                .mainReasons(mainReasons(rows))
                .build();
    }

    private List<RagQualityCheckDto> buildChecks(List<RagMetricRowDto> rows) {
        return rows.stream()
                .sorted(Comparator
                        .comparingInt((RagMetricRowDto row) -> checkRank(row.status()))
                        .thenComparing(RagMetricRowDto::metricName, Comparator.nullsLast(String::compareTo)))
                .limit(5)
                .map(row -> checkFromMetric(row, row.metricName(), firstNonBlank(row.formulaLabel(), row.sourceLabel(), row.metricCode())))
                .filter(Objects::nonNull)
                .toList();
    }

    private int checkRank(String status) {
        return switch (normalizeStatus(status)) {
            case "fail" -> 0;
            case "warn" -> 1;
            case "no_data" -> 2;
            default -> 3;
        };
    }

    private RagMetricDrilldownDto buildMetricDrilldown(
            String selectedMetric,
            List<MetricSpec> metricSpecs,
            List<RagMetricRowDto> rows,
            List<AgentOpsEvaluationRun> runs,
            List<AgentOpsEvaluationRunScenario> runScenarios,
            Map<UUID, AgentOpsPackageScenario> packageScenarioById,
            List<AgentOpsRunSignalValue> signals
    ) {
        MetricSpec spec = metricSpec(metricSpecs, selectedMetric);
        RagMetricRowDto selectedRow = rows.stream()
                .filter(row -> row.metricCode().equals(selectedMetric))
                .findFirst()
                .orElse(null);
        if (spec == null || selectedRow == null) {
            return RagMetricDrilldownDto.builder()
                    .metricCode(selectedMetric)
                    .metricName(selectedMetric)
                    .worstRuns(List.of())
                    .insights(List.of("Метрика не найдена в каталоге RAG-оценки."))
                    .build();
        }

        Map<UUID, List<AgentOpsRunSignalValue>> signalsByRun = signals.stream()
                .filter(signal -> signal.getRunId() != null)
                .collect(Collectors.groupingBy(AgentOpsRunSignalValue::getRunId));
        Map<UUID, List<AgentOpsEvaluationRunScenario>> scenariosByRun = runScenarios.stream()
                .filter(scenario -> scenario.getRunId() != null)
                .collect(Collectors.groupingBy(AgentOpsEvaluationRunScenario::getRunId));

        Comparator<RagMetricDrilldownRunDto> bySeverity = spec.higherIsBetter()
                ? Comparator.comparing(RagMetricDrilldownRunDto::value, Comparator.nullsLast(BigDecimal::compareTo))
                : Comparator.comparing(RagMetricDrilldownRunDto::value, Comparator.nullsLast(BigDecimal::compareTo)).reversed();

        List<RagMetricDrilldownRunDto> worstRuns = runs.stream()
                .map(run -> {
                    List<AgentOpsRunSignalValue> runSignals = signalsByRun.getOrDefault(run.getId(), List.of());
                    BigDecimal value = firstNonNull(
                            new SignalAggregation(runSignals).derive(spec),
                            deriveFromSignals(spec, new SignalIndex(runSignals))
                    );
                    if (value == null) {
                        return null;
                    }
                    AgentOpsEvaluationRunScenario runScenario = scenariosByRun.getOrDefault(run.getId(), List.of()).stream()
                            .findFirst()
                            .orElse(null);
                    AgentOpsPackageScenario packageScenario = runScenario == null ? null : packageScenarioById.get(runScenario.getScenarioId());
                    return RagMetricDrilldownRunDto.builder()
                            .runId(run.getId())
                            .agentName(run.getAgentName())
                            .scenarioCode(packageScenario == null ? null : packageScenario.getCode())
                            .scenarioName(packageScenario == null ? firstNonBlank(run.getDialogRef(), "Сценарий без привязки") : packageScenario.getName())
                            .environment(run.getEnvironment())
                            .startedAt(run.getStartedAt())
                            .value(scale(value))
                            .status(statusForValue(spec, null, value))
                            .details(drilldownDetails(spec, value, runSignals))
                            .inspectorPath(runInspectorPath(run.getId(), spec.code()))
                            .evidenceTracePath(evidenceTracePath(run.getId(), spec.code()))
                            .build();
                })
                .filter(Objects::nonNull)
                .sorted(bySeverity)
                .limit(5)
                .toList();

        List<String> insights = new ArrayList<>();
        if (worstRuns.isEmpty()) {
            insights.add("Нет run-level сигналов для выбранной метрики за период.");
        } else {
            long failed = worstRuns.stream()
                    .filter(run -> "fail".equals(normalizeStatus(run.status())))
                    .count();
            if (failed > 0) {
                insights.add("В худших прогонах есть провалы по выбранной метрике: " + failed + ".");
            }
            insights.add("Порог: " + selectedRow.targetLabel() + ".");
        }
        if ("no_data".equals(selectedRow.status())) {
            insights.add("Для метрики не найдено агрегированных результатов или сигналов.");
        }
        return RagMetricDrilldownDto.builder()
                .metricCode(spec.code())
                .metricName(selectedRow.metricName())
                .worstRuns(worstRuns)
                .insights(insights.stream().distinct().toList())
                .build();
    }

    private List<RagVersionComparisonDto> buildVersionComparison(
            List<AgentOpsEvaluationRun> currentRuns,
            List<AgentOpsEvaluationRun> compareRuns,
            List<AgentOpsScorecard> currentScorecards,
            List<AgentOpsScorecard> compareScorecards
    ) {
        Map<UUID, List<AgentOpsScorecard>> currentByVersion = currentScorecards.stream()
                .filter(scorecard -> scorecard.getModelVersionId() != null)
                .collect(Collectors.groupingBy(AgentOpsScorecard::getModelVersionId, LinkedHashMap::new, Collectors.toList()));
        Map<UUID, List<AgentOpsScorecard>> compareByVersion = compareScorecards.stream()
                .filter(scorecard -> scorecard.getModelVersionId() != null)
                .collect(Collectors.groupingBy(AgentOpsScorecard::getModelVersionId, LinkedHashMap::new, Collectors.toList()));
        Map<UUID, Long> runCountByVersion = currentRuns.stream()
                .map(AgentOpsEvaluationRun::getModelVersionId)
                .filter(Objects::nonNull)
                .collect(Collectors.groupingBy(Function.identity(), LinkedHashMap::new, Collectors.counting()));

        return currentByVersion.entrySet().stream()
                .map(entry -> {
                    BigDecimal score = average(entry.getValue().stream()
                            .map(AgentOpsScorecard::getTotalScore)
                            .filter(Objects::nonNull)
                            .map(this::normalizeScore)
                            .toList());
                    BigDecimal compareScore = average(compareByVersion.getOrDefault(entry.getKey(), List.of()).stream()
                            .map(AgentOpsScorecard::getTotalScore)
                            .filter(Objects::nonNull)
                            .map(this::normalizeScore)
                            .toList());
                    BigDecimal delta = score == null || compareScore == null ? null : score.subtract(compareScore);
                    int runCount = runCountByVersion.getOrDefault(entry.getKey(), 0L).intValue();
                    return RagVersionComparisonDto.builder()
                            .modelVersionId(entry.getKey())
                            .versionLabel(entry.getKey().toString())
                            .score(scale(score))
                            .delta(scale(delta))
                            .runCount(runCount)
                            .status(scoreStatus(score))
                            .build();
                })
                .sorted(Comparator.comparing(RagVersionComparisonDto::score, Comparator.nullsLast(BigDecimal::compareTo)).reversed())
                .toList();
    }

    private List<String> buildEmptyReasons(
            Optional<AgentOpsScenarioPackage> selectedPackage,
            List<AgentOpsEvaluationRun> scopedCurrentRuns,
            Optional<AgentOpsEvaluationRun> sampleRun,
            List<RagMetricRowDto> rows,
            List<AgentOpsRunSignalValue> scopedCurrentSignals,
            List<AgentOpsPackageScenario> packageScenarios
    ) {
        List<String> reasons = new ArrayList<>();
        if (selectedPackage.isPresent() && packageScenariosForPackage(packageScenarios, selectedPackage.get().getId()).isEmpty()) {
            reasons.add("В выбранном сценарном пакете нет активных сценариев.");
        }
        if (scopedCurrentRuns.isEmpty()) {
            reasons.add("За выбранный период и фильтры не найдено прогонов оценки.");
        }
        if (sampleRun.isEmpty()) {
            reasons.add("Нет прогона, из которого можно показать пример ответа, трассировку и цитаты.");
        }
        if (scopedCurrentSignals.isEmpty()) {
            reasons.add("Нет сохранённых run-level сигналов для расчёта RAG-метрик.");
        }
        long noDataRows = rows.stream().filter(row -> "no_data".equals(row.status())).count();
        if (noDataRows > 0) {
            reasons.add("Не хватает данных для расчёта метрик: " + noDataRows + " из " + rows.size() + ".");
        }
        return reasons.stream().distinct().toList();
    }

    private RagQualityCheckDto checkFromMetric(RagMetricRowDto row, String title, String details) {
        if (row == null) {
            return null;
        }
        String normalizedStatus = normalizeStatus(row.status());
        return RagQualityCheckDto.builder()
                .checkCode(row.metricCode())
                .title(title)
                .status(normalizedStatus)
                .value(row.value())
                .details("no_data".equals(row.status()) ? "Нет сигнала за выбранный период" : details)
                .severity("fail".equals(normalizedStatus) ? "high" : "warn".equals(normalizedStatus) ? "medium" : "low")
                .build();
    }

    private RagAnswerPanelDto buildAnswerPanel(
            AgentOpsEvaluationRun run,
            List<AgentOpsEvaluationRunScenario> runScenarios,
            List<AgentOpsPackageScenario> packageScenarios,
            List<AgentOpsRunTraceEvent> traceEvents,
            List<AgentOpsRunSignalValue> signals,
            List<AgentOpsEvidenceArtifact> artifacts,
            List<AgentOpsEvidenceLink> links
    ) {
        Optional<AgentOpsEvaluationRunScenario> runScenario = runScenarios.stream().findFirst();
        Optional<AgentOpsPackageScenario> packageScenario = runScenario
                .flatMap(value -> packageScenarios.stream()
                        .filter(scenario -> scenario.getId().equals(value.getScenarioId()))
                        .findFirst());
        Map<String, Object> scenarioInput = packageScenario.map(value -> safeMap(value.getInputPayload())).orElseGet(Map::of);
        Map<String, Object> scenarioExpected = packageScenario.map(value -> safeMap(value.getExpectedOutcome())).orElseGet(Map::of);
        Map<String, Object> scenarioMetadata = runScenario.map(value -> safeMap(value.getMetadata())).orElseGet(Map::of);

        String request = firstNonBlank(
                firstText(scenarioInput, "query", "question", "request", "prompt", "userMessage"),
                firstText(scenarioMetadata, "query", "question", "request", "prompt", "userMessage"),
                "Нет примера запроса для выбранных фильтров"
        );
        String answer = firstNonBlank(
                firstText(scenarioMetadata, "answer", "actualAnswer", "response", "agentAnswer", "output"),
                firstText(scenarioExpected, "answer", "expectedAnswer", "response", "expected", null),
                traceEvents.stream()
                        .map(event -> firstText(safeMap(event.getPayload()), "answer", "response", "output", "completion", "text"))
                        .filter(Objects::nonNull)
                        .reduce((left, right) -> right)
                        .orElse(null),
                "Нет сохраненного ответа агента для выбранного run"
        );

        List<RagCitationDto> citations = buildCitations(artifacts, links);
        List<RagTraceItemDto> trace = traceEvents.stream()
                .sorted(Comparator.comparing(AgentOpsRunTraceEvent::getOffsetMs, Comparator.nullsLast(Long::compareTo)))
                .map(this::mapTrace)
                .toList();
        List<RagSignalItemDto> signalItems = signals.stream()
                .map(this::mapSignal)
                .toList();
        Map<String, Object> jsonPreview = new LinkedHashMap<>();
        if (run != null) {
            jsonPreview.put("runId", run.getId());
            jsonPreview.put("agentName", run.getAgentName());
            jsonPreview.put("environment", run.getEnvironment());
            jsonPreview.put("status", run.getStatus());
            jsonPreview.put("score", run.getTotalScore());
        }
        jsonPreview.put("scenarioMetadata", scenarioMetadata);
        jsonPreview.put("signals", signalItems.stream().limit(12).map(RagSignalItemDto::code).toList());

        return RagAnswerPanelDto.builder()
                .tabs(List.of(
                        new RagPanelTabDto("answer", "Пример ответа", citations.size(), citations.isEmpty() ? "warn" : "ok"),
                        new RagPanelTabDto("trace", "Трассировка", trace.size(), trace.isEmpty() ? "warn" : "ok"),
                        new RagPanelTabDto("signals", "Сигналы", signalItems.size(), signalItems.isEmpty() ? "warn" : "ok"),
                        new RagPanelTabDto("json", "JSON", jsonPreview.size(), "ok")
                ))
                .activeTab("answer")
                .request(request)
                .scenario(packageScenario.map(AgentOpsPackageScenario::getName)
                        .orElseGet(() -> run == null ? "Нет выбранного сценария" : firstNonBlank(run.getDialogRef(), "Нет выбранного сценария")))
                .runId(run == null ? null : run.getId())
                .answer(answer)
                .citations(citations)
                .trace(trace)
                .signals(signalItems)
                .evidenceSummary(RagEvidenceSummaryDto.builder()
                        .citationCount(citations.size())
                        .artifactCount(artifacts == null ? 0 : artifacts.size())
                        .evidenceLinkCount(links == null ? 0 : links.size())
                        .traceEventCount(trace.size())
                        .signalCount(signalItems.size())
                        .inspectorPath(run == null ? null : runInspectorPath(run.getId(), null))
                        .evidenceTracePath(run == null ? null : evidenceTracePath(run.getId(), null))
                        .build())
                .jsonPreview(jsonPreview)
                .build();
    }

    private String runInspectorPath(UUID runId, String metricCode) {
        if (runId == null) {
            return null;
        }
        String path = "/agentops/run-inspector?runId=" + runId;
        return metricCode == null || metricCode.isBlank() ? path : path + "&selectedMetricCode=" + metricCode;
    }

    private String evidenceTracePath(UUID runId, String metricCode) {
        if (runId == null) {
            return null;
        }
        String path = "/agentops/evidence-trace?runId=" + runId;
        return metricCode == null || metricCode.isBlank() ? path : path + "&selectedMetricCode=" + metricCode;
    }

    private List<RagCitationDto> buildCitations(List<AgentOpsEvidenceArtifact> artifacts, List<AgentOpsEvidenceLink> links) {
        Map<UUID, AgentOpsEvidenceArtifact> artifactsById = artifacts.stream()
                .filter(artifact -> artifact.getId() != null)
                .collect(Collectors.toMap(AgentOpsEvidenceArtifact::getId, Function.identity(), (left, right) -> left));
        List<RagCitationDto> citations = new ArrayList<>();
        for (AgentOpsEvidenceLink link : links) {
            AgentOpsEvidenceArtifact artifact = artifactsById.get(link.getEvidenceArtifactId());
            Map<String, Object> artifactMetadata = artifact == null ? Map.of() : safeMap(artifact.getMetadata());
            Map<String, Object> linkMetadata = safeMap(link.getMetadata());
            citations.add(RagCitationDto.builder()
                    .rank(citations.size() + 1)
                    .title(firstNonBlank(
                            artifact == null ? null : artifact.getName(),
                            firstText(artifactMetadata, "title", "documentTitle", "name", null, null),
                            firstText(linkMetadata, "title", "documentTitle", "name", null, null),
                            link.getObjectRef()
                    ))
                    .sourceType(firstNonBlank(artifact == null ? null : artifact.getArtifactType(), link.getObjectType(), "Внутренний документ"))
                    .version(firstNonBlank(firstText(artifactMetadata, "version", "docVersion", null, null, null), firstText(linkMetadata, "version", "docVersion", null, null, null)))
                    .date(firstNonBlank(firstText(artifactMetadata, "date", "publishedAt", "updatedAt", null, null), firstText(linkMetadata, "date", "publishedAt", "updatedAt", null, null)))
                    .page(firstNonBlank(firstText(artifactMetadata, "page", "pageNumber", null, null, null), firstText(linkMetadata, "page", "pageNumber", null, null, null)))
                    .supportStatus(supportStatus(link))
                    .snippet(firstNonBlank(firstText(linkMetadata, "snippet", "quote", "text", null, null), firstText(artifactMetadata, "snippet", "quote", "text", null, null)))
                    .build());
        }
        if (citations.isEmpty()) {
            for (AgentOpsEvidenceArtifact artifact : artifacts) {
                Map<String, Object> metadata = safeMap(artifact.getMetadata());
                citations.add(RagCitationDto.builder()
                        .rank(citations.size() + 1)
                        .title(firstNonBlank(artifact.getName(), firstText(metadata, "title", "documentTitle", "name", null, null)))
                        .sourceType(firstNonBlank(artifact.getArtifactType(), "Внутренний документ"))
                        .version(firstText(metadata, "version", "docVersion", null, null, null))
                        .date(firstText(metadata, "date", "publishedAt", "updatedAt", null, null))
                        .page(firstText(metadata, "page", "pageNumber", null, null, null))
                        .supportStatus("Подтверждает")
                        .snippet(firstText(metadata, "snippet", "quote", "text", null, null))
                        .build());
            }
        }
        return citations.stream().limit(5).toList();
    }

    private RagTraceItemDto mapTrace(AgentOpsRunTraceEvent event) {
        Map<String, Object> payload = safeMap(event.getPayload());
        return RagTraceItemDto.builder()
                .id(event.getId())
                .eventType(event.getEventType())
                .name(event.getName())
                .status(event.getStatus())
                .startedAt(event.getStartedAt())
                .offsetMs(event.getOffsetMs())
                .durationMs(event.getDurationMs())
                .toolName(event.getToolName())
                .summary(firstNonBlank(
                        firstText(payload, "summary", "outputSummary", "decisionReason", "result", "response"),
                        event.getDecisionReason()
                ))
                .build();
    }

    private RagSignalItemDto mapSignal(AgentOpsRunSignalValue signal) {
        return RagSignalItemDto.builder()
                .id(signal.getId())
                .code(signal.getSignalCode())
                .signalType(signal.getSignalType())
                .value(jsonValue(signal.getValue()))
                .numericValue(signal.getNumericValue())
                .unit(signal.getUnit())
                .source(signal.getSource())
                .observedAt(signal.getObservedAt())
                .qualityStatus(signal.getQualityStatus())
                .build();
    }

    private List<String> buildWarnings(
            ResolvedRequest resolved,
            Optional<AgentOpsEvaluationRun> sampleRun,
            List<RagMetricRowDto> rows,
            List<AgentOpsScorecard> compareScorecards
    ) {
        List<String> warnings = new ArrayList<>();
        if (sampleRun.isEmpty()) {
            warnings.add("Нет прогона для выбранных фильтров.");
        }
        if (compareScorecards.isEmpty()) {
            warnings.add("Нет scorecard за период сравнения.");
        }
        long noData = rows.stream().filter(row -> "no_data".equals(row.status())).count();
        if (noData > 0) {
            warnings.add("Часть RAG-метрик не имеет сигналов: " + noData + ".");
        }
        return warnings;
    }

    private Optional<AgentOpsEvaluationRun> selectRun(ResolvedRequest resolved, List<AgentOpsEvaluationRun> runs) {
        if (resolved.selectedRunId() != null) {
            Optional<AgentOpsEvaluationRun> selected = runs.stream()
                    .filter(run -> resolved.selectedRunId().equals(run.getId()))
                    .findFirst();
            if (selected.isPresent()) {
                return selected;
            }
            return Optional.empty();
        }
        return runs.stream().findFirst();
    }

    private Optional<AgentOpsScorecard> latestScorecard(List<AgentOpsScorecard> scorecards, UUID preferredScorecardId) {
        if (preferredScorecardId != null) {
            Optional<AgentOpsScorecard> preferred = scorecards.stream()
                    .filter(scorecard -> preferredScorecardId.equals(scorecard.getId()))
                    .findFirst();
            if (preferred.isPresent()) {
                return preferred;
            }
        }
        return scorecards.stream()
                .max(Comparator.comparing(AgentOpsScorecard::getCalculatedAt, Comparator.nullsLast(OffsetDateTime::compareTo)));
    }

    private Map<String, AgentOpsMetricResult> latestByMetricCode(List<AgentOpsMetricResult> results) {
        Map<String, AgentOpsMetricResult> latest = new LinkedHashMap<>();
        results.stream()
                .sorted(Comparator.comparing(AgentOpsMetricResult::getCalculatedAt, Comparator.nullsLast(OffsetDateTime::compareTo)).reversed())
                .forEach(result -> latest.putIfAbsent(result.getMetricCode(), result));
        return latest;
    }

    private String resolveSelectedMetric(String requested, List<RagMetricRowDto> rows) {
        if (requested != null && rows.stream().anyMatch(row -> requested.equals(row.metricCode()))) {
            return requested;
        }
        return rows.stream()
                .filter(row -> "fail".equals(normalizeStatus(row.status())) || "warn".equals(normalizeStatus(row.status())))
                .map(RagMetricRowDto::metricCode)
                .findFirst()
                .orElseGet(() -> rows.isEmpty() ? null : rows.get(0).metricCode());
    }

    private RagMetricRowDto copyMetricRow(RagMetricRowDto row, boolean selected) {
        return RagMetricRowDto.builder()
                .groupCode(row.groupCode())
                .metricCode(row.metricCode())
                .metricName(row.metricName())
                .formulaLabel(row.formulaLabel())
                .sourceLabel(row.sourceLabel())
                .sourceSignalCode(row.sourceSignalCode())
                .type(row.type())
                .targetLabel(row.targetLabel())
                .value(row.value())
                .delta(row.delta())
                .direction(row.direction())
                .quality(row.quality())
                .status(row.status())
                .selected(selected)
                .build();
    }

    private BigDecimal averageRunScore(List<AgentOpsEvaluationRun> runs, UUID packageId) {
        List<BigDecimal> scores = runs.stream()
                .filter(run -> packageId == null || packageId.equals(run.getPackageId()))
                .map(AgentOpsEvaluationRun::getTotalScore)
                .filter(Objects::nonNull)
                .map(this::normalizeScore)
                .toList();
        return average(scores);
    }

    private BigDecimal averageMetricScore(List<RagMetricRowDto> rows, List<MetricSpec> metricSpecs) {
        Map<String, MetricSpec> specsByCode = metricSpecsByCode(metricSpecs);
        List<BigDecimal> scores = rows.stream()
                .map(row -> {
                    MetricSpec spec = specsByCode.get(row.metricCode());
                    if (spec == null || row.value() == null) {
                        return null;
                    }
                    if (spec.higherIsBetter()) {
                        if (spec.target().compareTo(BigDecimal.ONE) > 0) {
                            return BigDecimal.ONE.min(row.value().divide(spec.target(), 6, RoundingMode.HALF_UP));
                        }
                        return BigDecimal.ONE.min(row.value());
                    }
                    if (spec.target().compareTo(BigDecimal.ZERO) == 0) {
                        return BigDecimal.ONE;
                    }
                    BigDecimal ratio = row.value().divide(spec.target(), 6, RoundingMode.HALF_UP);
                    return BigDecimal.ONE.subtract(BigDecimal.ZERO.max(ratio.subtract(BigDecimal.ONE))).max(BigDecimal.ZERO).min(BigDecimal.ONE);
                })
                .filter(Objects::nonNull)
                .toList();
        return average(scores);
    }

    private BigDecimal averageDelta(List<RagMetricRowDto> rows) {
        return average(rows.stream().map(RagMetricRowDto::delta).filter(Objects::nonNull).toList());
    }

    private BigDecimal average(List<BigDecimal> values) {
        if (values.isEmpty()) {
            return null;
        }
        BigDecimal total = values.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return total.divide(BigDecimal.valueOf(values.size()), 6, RoundingMode.HALF_UP);
    }

    private List<String> mainReasons(List<RagMetricRowDto> rows) {
        return rows.stream()
                .filter(row -> "fail".equals(normalizeStatus(row.status())) || "warn".equals(normalizeStatus(row.status())))
                .limit(3)
                .map(row -> row.metricName() + ": " + row.targetLabel())
                .toList();
    }

    private String statusForValue(MetricSpec spec, AgentOpsMetricDefinition definition, BigDecimal value) {
        if (value == null) {
            return "no_data";
        }
        BigDecimal passThreshold = firstNonNull(definition == null ? null : definition.getPassThreshold(), spec.target());
        BigDecimal warnThreshold = firstNonNull(definition == null ? null : definition.getWarnThreshold(), defaultWarnThreshold(spec, passThreshold));
        boolean higherIsBetter = higherIsBetter(spec, definition);
        int comparison = value.compareTo(passThreshold);
        boolean pass = higherIsBetter ? comparison >= 0 : comparison <= 0;
        if (pass) {
            return "pass";
        }
        boolean warn = higherIsBetter
                ? value.compareTo(warnThreshold) >= 0
                : value.compareTo(warnThreshold) <= 0;
        return warn ? "warn" : "fail";
    }

    private DeltaTone deltaTone(MetricSpec spec, AgentOpsMetricDefinition definition, BigDecimal delta) {
        if (delta == null) {
            return new DeltaTone("FLAT", "NO_BASELINE");
        }
        if (delta.abs().compareTo(bd("0.0001")) <= 0) {
            return new DeltaTone("FLAT", "UNCHANGED");
        }
        boolean up = delta.signum() > 0;
        boolean improved = higherIsBetter(spec, definition) ? up : !up;
        return new DeltaTone(up ? "UP" : "DOWN", improved ? "IMPROVED" : "DEGRADED");
    }

    private BigDecimal defaultWarnThreshold(MetricSpec spec, BigDecimal passThreshold) {
        return spec.higherIsBetter()
                ? passThreshold.multiply(bd("0.9"))
                : passThreshold.multiply(bd("1.25"));
    }

    private boolean higherIsBetter(MetricSpec spec, AgentOpsMetricDefinition definition) {
        String direction = definition == null ? null : definition.getDirection();
        if (direction == null || direction.isBlank()) {
            return spec.higherIsBetter();
        }
        String normalized = direction.toLowerCase(Locale.ROOT);
        if (normalized.contains("lower")) {
            return false;
        }
        if (normalized.contains("higher")) {
            return true;
        }
        return spec.higherIsBetter();
    }

    private boolean higherIsBetter(AgentOpsMetricDefinition definition) {
        String direction = definition == null ? null : definition.getDirection();
        if (direction == null || direction.isBlank()) {
            return true;
        }
        return !direction.toLowerCase(Locale.ROOT).contains("lower");
    }

    private String targetLabel(MetricSpec spec, AgentOpsMetricDefinition definition) {
        BigDecimal passThreshold = firstNonNull(definition == null ? null : definition.getPassThreshold(), spec.target());
        boolean higherIsBetter = higherIsBetter(spec, definition);
        String arrow = higherIsBetter ? "↑ ≥ " : "↓ ≤ ";
        return arrow + passThreshold.stripTrailingZeros().toPlainString();
    }

    private String scoreStatus(BigDecimal score) {
        if (score == null) {
            return "no_data";
        }
        if (score.compareTo(bd("0.80")) >= 0) {
            return "pass";
        }
        if (score.compareTo(bd("0.70")) >= 0) {
            return "warn";
        }
        return "fail";
    }

    private String normalizeStatus(String status) {
        if (status == null) {
            return "no_data";
        }
        String value = status.toLowerCase(Locale.ROOT);
        if (value.equals("ok") || value.equals("pass") || value.equals("passed") || value.equals("success")) {
            return "ok";
        }
        if (value.equals("warning")) {
            return "warn";
        }
        if (value.equals("failed")) {
            return "fail";
        }
        return value;
    }

    private String grade(BigDecimal score) {
        if (score == null) {
            return "-";
        }
        if (score.compareTo(bd("0.90")) >= 0) {
            return "A";
        }
        if (score.compareTo(bd("0.80")) >= 0) {
            return "B";
        }
        if (score.compareTo(bd("0.70")) >= 0) {
            return "C";
        }
        return "D";
    }

    private String gradeLabel(BigDecimal score) {
        if (score == null) {
            return "Нет данных";
        }
        if (score.compareTo(bd("0.80")) >= 0) {
            return "Хорошо";
        }
        if (score.compareTo(bd("0.70")) >= 0) {
            return "Требует внимания";
        }
        return "Критично";
    }

    private BigDecimal normalizeScore(BigDecimal value) {
        if (value == null) {
            return null;
        }
        if (value.compareTo(BigDecimal.ONE) > 0) {
            return value.divide(ONE_HUNDRED, 6, RoundingMode.HALF_UP);
        }
        return value;
    }

    private BigDecimal ratio(BigDecimal numerator, BigDecimal denominator) {
        if (numerator == null || denominator == null || denominator.compareTo(BigDecimal.ZERO) == 0) {
            return null;
        }
        return numerator.divide(denominator, 6, RoundingMode.HALF_UP);
    }

    private BigDecimal scale(BigDecimal value) {
        if (value == null) {
            return null;
        }
        return value.setScale(4, RoundingMode.HALF_UP).stripTrailingZeros();
    }

    private Map<String, Object> safeMap(Json json) {
        try {
            return jsonService.toMap(json);
        } catch (RuntimeException ignored) {
            return Map.of();
        }
    }

    private Object jsonValue(Json json) {
        if (json == null) {
            return null;
        }
        try {
            return jsonService.toMap(json);
        } catch (RuntimeException ignored) {
            return json.asString();
        }
    }

    private List<String> safeStringList(Json json) {
        if (json == null) {
            return List.of();
        }
        try {
            return jsonService.toStringList(json);
        } catch (RuntimeException ignored) {
            return List.of();
        }
    }

    private String normalizeSegment(String value) {
        if (value == null) {
            return "";
        }
        return value.trim()
                .toLowerCase(Locale.ROOT)
                .replace(' ', '_')
                .replace('-', '_');
    }

    private String segmentLabel(String value) {
        if (value == null || value.isBlank()) {
            return "Без сегмента";
        }
        String normalized = value.replace('_', ' ').trim();
        return normalized.isEmpty()
                ? "Без сегмента"
                : normalized.substring(0, 1).toUpperCase(Locale.ROOT) + normalized.substring(1);
    }

    private String drilldownDetails(MetricSpec spec, BigDecimal value, List<AgentOpsRunSignalValue> signals) {
        SignalIndex index = new SignalIndex(signals);
        return switch (spec.code()) {
            case "unsupported_claim_rate" -> "Неподтверждённых утверждений: "
                    + formatSignal(index.numeric("unsupported_claim_count"))
                    + " из "
                    + formatSignal(index.numeric("answer_claim_count"));
            case "cross_source_consistency" -> "Противоречий между источниками: "
                    + formatSignal(firstNonNull(index.numeric("contradiction_pair_count"), index.numeric("contradiction_flag")));
            case "source_freshness" -> "Индекс свежести источников: " + formatSignal(value);
            case "retrieval_latency_p95_ms", "answer_latency_p95_ms" -> "Наблюдаемая задержка: " + formatSignal(value) + " мс";
            case "tool_error_rate" -> "Ошибок инструментов: "
                    + formatSignal(index.numeric("tool_error_count"))
                    + " из "
                    + formatSignal(index.numeric("tool_call_count"));
            default -> "Значение метрики: " + formatSignal(value);
        };
    }

    private String formatSignal(BigDecimal value) {
        return value == null ? "нет данных" : value.setScale(4, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    private String firstText(Map<String, Object> map, String key1, String key2, String key3, String key4, String key5) {
        if (map == null || map.isEmpty()) {
            return null;
        }
        for (String key : new String[]{key1, key2, key3, key4, key5}) {
            if (key != null && map.containsKey(key) && map.get(key) != null) {
                String value = String.valueOf(map.get(key)).trim();
                if (!value.isEmpty()) {
                    return value;
                }
            }
        }
        return null;
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.trim().isEmpty()) {
                return value.trim();
            }
        }
        return null;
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

    private boolean matchesAgent(String actual, String expected) {
        if (expected == null || expected.isBlank()) {
            return true;
        }
        return actual != null && actual.toLowerCase(Locale.ROOT).contains(expected.toLowerCase(Locale.ROOT));
    }

    private OffsetDateTime toOffset(Instant instant, OffsetDateTime fallback) {
        return instant == null ? fallback : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private String blankToDefault(String value, String fallback) {
        String normalized = blankToNull(value);
        return normalized == null ? fallback : normalized;
    }

    private String normalizeAllToNull(String value) {
        String normalized = blankToNull(value);
        return normalized == null || "all".equalsIgnoreCase(normalized) ? null : normalized;
    }

    private String blankToNull(String value) {
        return value == null || value.trim().isEmpty() ? null : value.trim();
    }

    private List<MetricSpec> metricSpecs(
            Map<String, AgentOpsMetricDefinition> definitions,
            Map<UUID, AgentOpsMetricGroup> groups
    ) {
        Map<UUID, Integer> groupOrder = (groups == null ? Map.<UUID, AgentOpsMetricGroup>of() : groups).values().stream()
                .filter(group -> group.getId() != null)
                .collect(Collectors.toMap(AgentOpsMetricGroup::getId, AgentOpsMetricGroup::getSortOrder, (left, right) -> left, LinkedHashMap::new));
        return (definitions == null ? Map.<String, AgentOpsMetricDefinition>of() : definitions).values().stream()
                .filter(this::isRagDashboardMetric)
                .sorted(Comparator
                        .comparingInt((AgentOpsMetricDefinition definition) -> groupOrder.getOrDefault(definition.getGroupId(), Integer.MAX_VALUE))
                        .thenComparing(AgentOpsMetricDefinition::getCode, Comparator.nullsLast(String::compareTo)))
                .map(definition -> metricSpec(definition, groups == null ? null : groups.get(definition.getGroupId())))
                .toList();
    }

    private boolean isRagDashboardMetric(AgentOpsMetricDefinition definition) {
        if (definition == null || !definition.isActive()) {
            return false;
        }
        if ("rag".equalsIgnoreCase(definition.getSourceType())) {
            return true;
        }
        return containsIgnoreCase(safeStringList(definition.getTags()), "rag")
                || containsIgnoreCase(safeStringList(definition.getProfiles()), "rag-quality");
    }

    private boolean containsIgnoreCase(List<String> values, String expected) {
        return values.stream().anyMatch(value -> expected.equalsIgnoreCase(value));
    }

    private MetricSpec metricSpec(AgentOpsMetricDefinition definition, AgentOpsMetricGroup group) {
        String groupCode = firstNonBlank(group == null ? null : group.getCode(), definition.getSourceType(), "agentops");
        return new MetricSpec(
                groupCode,
                definition.getCode(),
                firstNonBlank(definition.getName(), definition.getCode()),
                definition.getFormula(),
                firstNonBlank(definition.getSignalSource(), definition.getSourceType()),
                firstNonBlank(metricSignalCode(definition), definition.getCode()),
                displayUnit(definition.getUnit()),
                null,
                firstNonNull(definition.getPassThreshold(), definition.getWarnThreshold(), definition.getFailThreshold(), BigDecimal.ONE),
                higherIsBetter(definition)
        );
    }

    private String metricSignalCode(AgentOpsMetricDefinition definition) {
        Map<String, Object> config = safeMap(definition.getFormulaConfig());
        for (String key : List.of("sourceSignalCode", "signalCode", "primarySignalCode")) {
            Object value = config.get(key);
            if (value != null && !String.valueOf(value).isBlank()) {
                return String.valueOf(value).trim();
            }
        }
        return null;
    }

    private String displayUnit(String unit) {
        if (unit == null || unit.isBlank()) {
            return null;
        }
        return switch (unit.toLowerCase(Locale.ROOT)) {
            case "ratio", "decimal" -> "Ср.";
            case "ms" -> "мс";
            case "usd" -> "$";
            default -> unit;
        };
    }

    private String readableCode(String code) {
        if (code == null || code.isBlank()) {
            return "Без группы";
        }
        String normalized = code.replace('_', ' ').replace('-', ' ').trim();
        return normalized.isBlank()
                ? "Без группы"
                : normalized.substring(0, 1).toUpperCase(Locale.ROOT) + normalized.substring(1);
    }

    private String[] metricCodes(List<MetricSpec> metricSpecs) {
        return (metricSpecs == null ? List.<MetricSpec>of() : metricSpecs).stream()
                .map(MetricSpec::code)
                .toArray(String[]::new);
    }

    private Map<String, MetricSpec> metricSpecsByCode(List<MetricSpec> metricSpecs) {
        return (metricSpecs == null ? List.<MetricSpec>of() : metricSpecs).stream()
                .collect(Collectors.toMap(MetricSpec::code, Function.identity(), (left, right) -> left, LinkedHashMap::new));
    }

    private MetricSpec metricSpec(List<MetricSpec> metricSpecs, String metricCode) {
        return (metricSpecs == null ? List.<MetricSpec>of() : metricSpecs).stream()
                .filter(spec -> spec.code().equals(metricCode))
                .findFirst()
                .orElse(null);
    }

    private String supportStatus(AgentOpsEvidenceLink link) {
        if (link.isVerified()) {
            return "Подтверждает";
        }
        String relationStatus = link.getRelationStatus();
        if (relationStatus == null) {
            return link.isRequired() ? "Требуется" : "Не проверено";
        }
        return supportStatusLabel(relationStatus);
    }

    private String supportStatusLabel(String status) {
        return switch (status.toLowerCase(Locale.ROOT)) {
            case "supports", "support", "supported" -> "Подтверждает";
            case "contradicts", "contradiction" -> "Противоречит";
            case "required" -> "Требуется";
            case "verified" -> "Проверено";
            case "unverified" -> "Не проверено";
            default -> status;
        };
    }

    private String periodLabel(OffsetDateTime start, OffsetDateTime end) {
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("dd.MM.yyyy");
        return formatter.format(start) + " - " + formatter.format(end);
    }

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }

    private record ResolvedRequest(
            UUID projectId,
            String agentName,
            UUID modelVersionId,
            String environment,
            String scenarioPackageCode,
            String segment,
            OffsetDateTime start,
            OffsetDateTime end,
            OffsetDateTime compareStart,
            OffsetDateTime compareEnd,
            UUID selectedRunId,
            String selectedMetricCode,
            String selectedScenarioCode
    ) {
        private boolean hasScenarioScope() {
            return selectedScenarioCode != null || (segment != null && !"all".equalsIgnoreCase(segment));
        }
    }

    private record MetricSpec(
            String groupCode,
            String code,
            String name,
            String formula,
            String sourceLabel,
            String sourceSignalCode,
            String type,
            String targetLabel,
            BigDecimal target,
            boolean higherIsBetter
    ) {
    }

    private record DeltaTone(String direction, String quality) {
    }

    private record DashboardSupportData(
            List<AgentOpsPackageScenario> packageScenarios,
            List<AgentOpsEvaluationRunScenario> currentRunScenarios,
            List<AgentOpsEvaluationRunScenario> compareRunScenarios,
            List<AgentOpsEvaluationRunScenario> availableRunScenarios,
            List<AgentOpsRunSignalValue> currentSignals,
            List<AgentOpsRunSignalValue> compareSignals,
            Map<UUID, Integer> scenarioCounts
    ) {
    }

    private record SegmentOption(String value, String label) {
    }

    private class SignalAggregation {

        private final Map<String, List<BigDecimal>> valuesByCode = new LinkedHashMap<>();

        private SignalAggregation(List<AgentOpsRunSignalValue> signals) {
            for (AgentOpsRunSignalValue signal : signals) {
                if (signal.getSignalCode() != null && signal.getNumericValue() != null) {
                    valuesByCode.computeIfAbsent(signal.getSignalCode(), ignored -> new ArrayList<>())
                            .add(signal.getNumericValue());
                }
            }
        }

        private BigDecimal derive(MetricSpec spec) {
            return switch (spec.code()) {
                case "context_utilization" -> ratio(sum("used_context_token_count"), sum("retrieved_context_token_count"));
                case "groundedness" -> ratio(sum("supported_claim_count"), sum("answer_claim_count"));
                case "citation_coverage" -> ratio(sum("citation_count"), sum("answer_claim_count"));
                case "unsupported_claim_rate" -> ratio(sum("unsupported_claim_count"), sum("answer_claim_count"));
                case "source_attribution_completeness" -> firstNonNull(
                        average("source_attribution_completeness", "source_attribution_score"),
                        ratio(sum("complete_citation_count", "source_attributed_citation_count"), sum("citation_count"))
                );
                case "cross_source_consistency" -> firstNonNull(
                        average("cross_source_consistency"),
                        inverseRatio("contradiction_pair_count", "checked_source_pair_count"),
                        inverseCappedSum("contradiction_flag")
                );
                case "source_freshness" -> average("source_freshness", "source_freshness_score", "source_freshness_index");
                case "knowledge_base_coverage" -> firstNonNull(
                        average("knowledge_base_coverage"),
                        ratio(sum("kb_covered_query_count"), sum("total_query_count"))
                );
                case "out_of_kb_handling" -> firstNonNull(
                        average("out_of_kb_handling"),
                        ratio(sum("correct_ook_answer_count"), sum("out_of_kb_query_count"))
                );
                case "ambiguity_resolution_quality" -> firstNonNull(
                        average("ambiguity_resolution_quality"),
                        ratio(sum("correct_ambiguity_resolution_count"), sum("ambiguous_query_count"))
                );
                case "retrieval_latency_p95_ms" -> p95("retrieval_latency_ms");
                case "answer_latency_p95_ms" -> p95("answer_latency_ms");
                case "token_cost" -> average("token_cost_usd", "cost_usd", "total_cost_usd");
                case "tool_error_rate" -> ratio(sum("tool_error_count"), sum("tool_call_count"));
                case "determinism" -> firstNonNull(
                        average("determinism"),
                        ratio(sum("deterministic_run_count"), sum("rerun_count"))
                );
                case "variance_across_runs" -> average("variance_across_runs", "answer_variance", "fact_jaccard_distance");
                case "drift_vs_baseline" -> average("drift_vs_baseline", "baseline_score_delta_abs");
                default -> null;
            };
        }

        private BigDecimal p95(String code) {
            List<BigDecimal> values = values(code).stream()
                    .sorted()
                    .toList();
            if (values.isEmpty()) {
                return null;
            }
            int index = (int) Math.ceil(values.size() * 0.95) - 1;
            return values.get(Math.max(0, Math.min(index, values.size() - 1)));
        }

        private BigDecimal average(String... codes) {
            List<BigDecimal> values = values(codes);
            return RagEvaluationDashboardService.this.average(values);
        }

        private BigDecimal sum(String... codes) {
            List<BigDecimal> values = values(codes);
            if (values.isEmpty()) {
                return null;
            }
            return values.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        }

        private BigDecimal inverseRatio(String numeratorCode, String denominatorCode) {
            BigDecimal value = ratio(sum(numeratorCode), sum(denominatorCode));
            return value == null ? null : BigDecimal.ONE.subtract(BigDecimal.ONE.min(value));
        }

        private BigDecimal inverseCappedSum(String code) {
            BigDecimal total = sum(code);
            return total == null ? null : BigDecimal.ONE.subtract(BigDecimal.ONE.min(total));
        }

        private List<BigDecimal> values(String... codes) {
            List<BigDecimal> values = new ArrayList<>();
            for (String code : codes) {
                values.addAll(valuesByCode.getOrDefault(code, List.of()));
            }
            return values;
        }
    }

    private class SignalIndex {

        private final Map<String, AgentOpsRunSignalValue> byCode;

        private SignalIndex(List<AgentOpsRunSignalValue> signals) {
            byCode = signals.stream()
                    .filter(signal -> signal.getSignalCode() != null)
                    .sorted(Comparator.comparing(AgentOpsRunSignalValue::getObservedAt, Comparator.nullsLast(OffsetDateTime::compareTo)).reversed())
                    .collect(Collectors.toMap(AgentOpsRunSignalValue::getSignalCode, Function.identity(), (left, right) -> left, LinkedHashMap::new));
        }

        private BigDecimal numeric(String code) {
            AgentOpsRunSignalValue signal = byCode.get(code);
            return signal == null ? null : signal.getNumericValue();
        }
    }
}
