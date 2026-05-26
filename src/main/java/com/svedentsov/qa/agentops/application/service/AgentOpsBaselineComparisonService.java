package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agent.registry.AgentRegistryService;
import com.svedentsov.qa.agent.registry.model.AgentDefinition;
import com.svedentsov.qa.agenttestbench.api.dto.AgentTestbenchDtos.BaselineDto;
import com.svedentsov.qa.agenttestbench.api.dto.AgentTestbenchDtos.CaseResultDto;
import com.svedentsov.qa.agenttestbench.api.dto.AgentTestbenchDtos.QualityCheckDto;
import com.svedentsov.qa.agenttestbench.api.dto.AgentTestbenchDtos.ScenarioDto;
import com.svedentsov.qa.agenttestbench.api.dto.AgentTestbenchDtos.ScenarioPackageDto;
import com.svedentsov.qa.agenttestbench.api.dto.AgentTestbenchDtos.ScenarioVersionDto;
import com.svedentsov.qa.agenttestbench.api.dto.AgentTestbenchDtos.TestbenchRunDto;
import com.svedentsov.qa.agenttestbench.application.service.AgentTestbenchService;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsAuditEventResponse;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsBaselineComparisonResponse;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsBaselineComparisonResponse.ActionDto;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsBaselineComparisonResponse.AssertionTransitionDto;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsBaselineComparisonResponse.AuditEventDto;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsBaselineComparisonResponse.BaselineFreshnessDto;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsBaselineComparisonResponse.BreadcrumbDto;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsBaselineComparisonResponse.CaseComparisonDto;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsBaselineComparisonResponse.CaseEvidenceDto;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsBaselineComparisonResponse.ComparisonDetailsDto;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsBaselineComparisonResponse.ContextDto;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsBaselineComparisonResponse.DistributionPointDto;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsBaselineComparisonResponse.FailedMetricDto;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsBaselineComparisonResponse.MetricDrillDownDto;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsBaselineComparisonResponse.MetricRowDto;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsBaselineComparisonResponse.MetricValueDto;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsBaselineComparisonResponse.PageStateDto;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsBaselineComparisonResponse.PromotionResultDto;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsBaselineComparisonResponse.RecommendationDto;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsBaselineComparisonResponse.ResponseDiffSegmentDto;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsBaselineComparisonResponse.ResponsePreviewDto;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsBaselineComparisonResponse.RunPairDto;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsBaselineComparisonResponse.RunSideDto;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsBaselineComparisonResponse.ScoreDistributionDto;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsBaselineComparisonResponse.ScoreHistoryPointDto;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsBaselineComparisonResponse.TabDto;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class AgentOpsBaselineComparisonService {

    private static final String NO_DATA = "нет данных";
    private static final int HISTORY_LIMIT = 10;
    private static final int SNIPPET_LIMIT = 900;

    private final AgentTestbenchService testbenchService;
    private final AgentRegistryService agentRegistryService;
    private final AgentOpsAuditService auditService;

    public Mono<AgentOpsBaselineComparisonResponse> getComparison(
            UUID candidateRunId,
            UUID explicitBaselineRunId,
            UUID scenarioId,
            UUID packageId
    ) {
        if (candidateRunId == null) {
            return Mono.error(new IllegalArgumentException("Не указан идентификатор запуска-кандидата"));
        }

        return testbenchService.getRun(candidateRunId)
                .flatMap(candidate -> resolveBaselineRunId(candidate, explicitBaselineRunId, scenarioId)
                        .flatMap(resolvedBaselineRunId -> {
                            Mono<Optional<TestbenchRunDto>> baselineMono = resolvedBaselineRunId
                                    .map(id -> testbenchService.getRun(id)
                                            .map(Optional::of)
                                            .defaultIfEmpty(Optional.empty()))
                                    .orElseGet(() -> Mono.just(Optional.empty()));
                            Mono<Optional<ScenarioVersionDto>> candidateVersionMono = optionalVersion(candidate.scenarioVersionId());
                            Mono<Optional<ScenarioContext>> scenarioContextMono = optionalScenario(candidate, packageId);
                            Mono<List<TestbenchRunDto>> historyMono = testbenchService
                                    .getRuns(candidate.agentName(), firstNonNull(scenarioId, candidate.scenarioId()), HISTORY_LIMIT)
                                    .collectList()
                                    .onErrorReturn(List.of());

                            return Mono.zip(baselineMono, candidateVersionMono, scenarioContextMono, historyMono)
                                    .flatMap(tuple -> {
                                        Optional<TestbenchRunDto> baseline = tuple.getT1();
                                        Mono<Optional<ScenarioVersionDto>> baselineVersionMono = baseline
                                                .map(run -> optionalVersion(run.scenarioVersionId()))
                                                .orElseGet(() -> Mono.just(Optional.empty()));
                                        Mono<List<CaseResultDto>> candidateCasesMono = caseResults(candidate);
                                        Mono<List<CaseResultDto>> baselineCasesMono = baseline
                                                .map(this::caseResults)
                                                .orElseGet(() -> Mono.just(List.of()));
                                        Mono<List<AuditEventDto>> auditEventsMono = auditEvents(candidate, baseline);
                                        return Mono.zip(baselineVersionMono, candidateCasesMono, baselineCasesMono, auditEventsMono)
                                                .map(caseTuple -> buildResponse(
                                                candidate,
                                                baseline,
                                                tuple.getT2(),
                                                caseTuple.getT1(),
                                                tuple.getT3(),
                                                tuple.getT4(),
                                                resolvedBaselineRunId,
                                                caseTuple.getT2(),
                                                caseTuple.getT3(),
                                                caseTuple.getT4()
                                        ));
                                    });
                        }));
    }

    public Mono<PromotionResultDto> promoteCandidate(UUID candidateRunId, String approvedBy) {
        return testbenchService.approveBaseline(candidateRunId, approvedBy)
                .flatMap(baseline -> auditService.record(
                                null,
                                "agent_testbench_baseline",
                                baseline.id(),
                                "baseline_promoted",
                                approvedBy,
                                Map.of(
                                        "runId", baseline.runId().toString(),
                                        "scenarioId", String.valueOf(baseline.scenarioId()),
                                        "baselineVersion", baseline.baselineVersion()
                                )
                        )
                        .onErrorResume(ignored -> Mono.empty())
                        .thenReturn(baseline))
                .map(this::promotionResult);
    }

    private AgentOpsBaselineComparisonResponse buildResponse(
            TestbenchRunDto candidate,
            Optional<TestbenchRunDto> baseline,
            Optional<ScenarioVersionDto> candidateVersion,
            Optional<ScenarioVersionDto> baselineVersion,
            Optional<ScenarioContext> scenarioContext,
            List<TestbenchRunDto> history,
            Optional<UUID> resolvedBaselineRunId,
            List<CaseResultDto> candidateCases,
            List<CaseResultDto> baselineCases,
            List<AuditEventDto> auditEvents
    ) {
        RunMetricsSnapshot candidateSnapshot = snapshot(candidate);
        RunMetricsSnapshot baselineSnapshot = baseline.map(this::snapshot).orElse(null);
        List<CaseComparisonDto> caseComparisons = caseComparisons(candidate, baseline, candidateCases, baselineCases);
        List<MetricRowDto> metrics = buildMetricRows(candidate, baseline, caseComparisons);
        List<AssertionTransitionDto> assertions = buildAssertions(candidate, baseline);
        RecommendationDto recommendation = recommendation(metrics, assertions, baseline.isPresent(), candidate, caseComparisons);
        ContextDto context = context(candidate, candidateVersion, scenarioContext);
        List<ScoreHistoryPointDto> scoreHistory = scoreHistory(history, candidate.runId(), resolvedBaselineRunId.orElse(null));

        return new AgentOpsBaselineComparisonResponse(
                breadcrumbs(context),
                tabs(),
                context,
                new RunPairDto(
                        runSide(candidate, context, candidateSnapshot, false),
                        baseline.map(run -> runSide(run, context, snapshot(run), true)).orElse(null)
                ),
                metrics,
                recommendation,
                details(candidate, baseline, candidateVersion, baselineVersion, metrics, caseComparisons),
                responsePreview(candidate, baseline),
                assertions,
                failedMetrics(metrics),
                metricDrillDown(metrics, assertions, caseComparisons, candidate, baseline),
                caseComparisons,
                scoreDistribution(history, candidate, baseline),
                scoreHistory,
                baselineFreshness(candidate, baseline, candidateVersion, baselineVersion, context),
                auditEvents,
                actions(candidate, baseline, recommendation),
                pageState(candidate, baseline, resolvedBaselineRunId),
                OffsetDateTime.now()
        );
    }

    private Mono<Optional<UUID>> resolveBaselineRunId(
            TestbenchRunDto candidate,
            UUID explicitBaselineRunId,
            UUID scenarioId
    ) {
        if (explicitBaselineRunId != null) {
            return Mono.just(Optional.of(explicitBaselineRunId));
        }
        UUID resolvedScenarioId = firstNonNull(scenarioId, candidate.scenarioId());
        if (resolvedScenarioId == null) {
            return Mono.just(Optional.empty());
        }
        return testbenchService.getCurrentBaseline(candidate.agentName(), resolvedScenarioId)
                .map(BaselineDto::runId)
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty())
                .onErrorReturn(Optional.empty());
    }

    private Mono<Optional<ScenarioVersionDto>> optionalVersion(UUID versionId) {
        if (versionId == null) {
            return Mono.just(Optional.empty());
        }
        return testbenchService.getVersion(versionId)
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty())
                .onErrorReturn(Optional.empty());
    }

    private Mono<Optional<ScenarioContext>> optionalScenario(TestbenchRunDto run, UUID packageId) {
        if (run.scenarioId() == null) {
            return Mono.just(Optional.empty());
        }
        return testbenchService.getPackages(run.agentName())
                .filter(pkg -> packageId == null || packageId.equals(pkg.id()))
                .flatMap(pkg -> testbenchService.getScenarios(pkg.id(), run.agentName())
                        .filter(scenario -> run.scenarioId().equals(scenario.id()))
                        .next()
                        .map(scenario -> new ScenarioContext(pkg, scenario)))
                .next()
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty())
                .onErrorReturn(Optional.empty());
    }

    private Mono<List<CaseResultDto>> caseResults(TestbenchRunDto run) {
        if (run == null || run.runId() == null) {
            return Mono.just(List.of());
        }
        List<CaseResultDto> fallback = caseResultsFromParsedOutput(run);
        try {
            var results = testbenchService.getRunCaseResults(run.runId());
            if (results == null) {
                return Mono.just(fallback);
            }
            return results.collectList()
                    .map(stored -> stored.isEmpty() ? fallback : stored)
                    .onErrorReturn(fallback);
        } catch (RuntimeException ignored) {
            return Mono.just(fallback);
        }
    }

    @SuppressWarnings("unchecked")
    private List<CaseResultDto> caseResultsFromParsedOutput(TestbenchRunDto run) {
        Map<String, Object> output = safeMap(run.parsedOutput());
        List<Map<String, Object>> items = new ArrayList<>();
        for (String key : List.of("testCases", "cases", "items", "results")) {
            Object value = output.get(key);
            if (value instanceof List<?> list) {
                list.stream()
                        .filter(Map.class::isInstance)
                        .map(item -> (Map<String, Object>) item)
                        .forEach(items::add);
                break;
            }
        }
        List<CaseResultDto> results = new ArrayList<>();
        for (int index = 0; index < items.size(); index++) {
            Map<String, Object> item = items.get(index);
            String caseKey = firstNonBlank(
                    stringValue(item.get("id")),
                    stringValue(item.get("caseId")),
                    stringValue(item.get("key")),
                    "case-" + (index + 1)
            );
            results.add(new CaseResultDto(
                    null,
                    run.runId(),
                    caseKey,
                    firstNonBlank(stringValue(item.get("title")), stringValue(item.get("name")), stringValue(item.get("requirement")), caseKey),
                    firstNonBlank(stringValue(item.get("status")), stringValue(item.get("verdict")), "PASS"),
                    firstNumber(item, "score", "qualityScore", "caseScore"),
                    firstNumber(item, "latencyMs", "durationMs", "latency_ms"),
                    firstNumber(item, "costUsd", "estimatedCostUsd", "cost_usd"),
                    Map.of("caseKey", caseKey),
                    item,
                    item,
                    index + 1,
                    null
            ));
        }
        return results;
    }

    private List<CaseComparisonDto> caseComparisons(
            TestbenchRunDto candidate,
            Optional<TestbenchRunDto> baseline,
            List<CaseResultDto> candidateCases,
            List<CaseResultDto> baselineCases
    ) {
        Map<String, CaseResultDto> candidateByKey = caseResultMap(candidateCases);
        Map<String, CaseResultDto> baselineByKey = caseResultMap(baselineCases);
        LinkedHashSet<String> keys = new LinkedHashSet<>();
        keys.addAll(baselineByKey.keySet());
        keys.addAll(candidateByKey.keySet());
        if (keys.isEmpty()) {
            return List.of();
        }
        return keys.stream()
                .map(key -> caseComparison(key, candidateByKey.get(key), baselineByKey.get(key), candidate, baseline))
                .toList();
    }

    private Map<String, CaseResultDto> caseResultMap(List<CaseResultDto> cases) {
        return safeList(cases).stream()
                .filter(item -> item.caseKey() != null && !item.caseKey().isBlank())
                .collect(Collectors.toMap(
                        item -> normalizeCaseKey(item.caseKey()),
                        Function.identity(),
                        (left, right) -> left,
                        LinkedHashMap::new
                ));
    }

    private CaseComparisonDto caseComparison(
            String key,
            CaseResultDto candidate,
            CaseResultDto baseline,
            TestbenchRunDto candidateRun,
            Optional<TestbenchRunDto> baselineRun
    ) {
        String candidateStatus = candidate == null ? "NO_DATA" : candidate.status();
        String baselineStatus = baseline == null ? "NO_DATA" : baseline.status();
        Double delta = candidate == null || baseline == null || candidate.score() == null || baseline.score() == null
                ? null
                : round(candidate.score() - baseline.score(), 4);
        String severity = caseSeverity(candidateStatus, baselineStatus, delta);
        return new CaseComparisonDto(
                key,
                firstNonBlank(
                        candidate == null ? null : candidate.title(),
                        baseline == null ? null : baseline.title(),
                        "Кейс " + key
                ),
                statusLabel(candidateStatus),
                baselineRun.isEmpty() ? NO_DATA : statusLabel(baselineStatus),
                candidate == null ? null : candidate.score(),
                baseline == null ? null : baseline.score(),
                delta == null ? "-" : signed(delta),
                candidate != null && baseline != null,
                !candidateStatus.equalsIgnoreCase(baselineStatus) || delta != null && Math.abs(delta) > 0.000001,
                severity
        );
    }

    private String caseSeverity(String candidateStatus, String baselineStatus, Double delta) {
        boolean candidatePass = isPass(candidateStatus);
        boolean baselinePass = isPass(baselineStatus);
        if (baselinePass && !candidatePass) {
            return "danger";
        }
        if (!baselinePass && candidatePass) {
            return "success";
        }
        if (delta != null) {
            if (delta < 0) {
                return "danger";
            }
            if (delta > 0) {
                return "success";
            }
        }
        if (containsAny(candidateStatus, "NO_DATA") || containsAny(baselineStatus, "NO_DATA")) {
            return "warning";
        }
        return "neutral";
    }

    private PairedStats pairedStats(List<CaseComparisonDto> cases) {
        List<Double> diffs = safeList(cases).stream()
                .filter(CaseComparisonDto::matched)
                .filter(item -> item.candidateScore() != null && item.baselineScore() != null)
                .map(item -> item.candidateScore() - item.baselineScore())
                .toList();
        if (diffs.size() < 2) {
            return PairedStats.unavailable();
        }
        double mean = diffs.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);
        double variance = diffs.stream()
                .mapToDouble(value -> Math.pow(value - mean, 2))
                .sum() / (diffs.size() - 1);
        double sd = Math.sqrt(Math.max(variance, 0.0));
        double se = sd / Math.sqrt(diffs.size());
        double critical = tCritical95(diffs.size() - 1);
        double low = mean - critical * se;
        double high = mean + critical * se;
        double pValue;
        if (se < 0.000001) {
            pValue = Math.abs(mean) < 0.000001 ? 1.0 : 0.0;
        } else {
            double t = Math.abs(mean / se);
            pValue = round(2.0 * (1.0 - normalCdf(t)), 4);
        }
        return new PairedStats(
                true,
                "[" + signed(round(low, 3)) + "; " + signed(round(high, 3)) + "]",
                pValue,
                pValue <= 0.05 ? "значимо, paired sample n=" + diffs.size() : "не значимо, paired sample n=" + diffs.size()
        );
    }

    private ContextDto context(
            TestbenchRunDto candidate,
            Optional<ScenarioVersionDto> candidateVersion,
            Optional<ScenarioContext> scenarioContext
    ) {
        ScenarioDto scenario = scenarioContext.map(ScenarioContext::scenario).orElse(null);
        ScenarioPackageDto pkg = scenarioContext.map(ScenarioContext::scenarioPackage).orElse(null);
        Map<String, Object> modelConfig = new LinkedHashMap<>();
        candidateVersion.map(ScenarioVersionDto::modelConfig).ifPresent(modelConfig::putAll);
        modelConfig.putAll(safeMap(candidate.metrics()));

        return new ContextDto(
                scenario == null ? "Сценарий " + shortId(candidate.scenarioId()) : scenario.title(),
                candidate.scenarioId(),
                scenario == null ? shortId(candidate.scenarioId()) : scenario.code(),
                candidate.agentName(),
                agentTitle(candidate.agentName()),
                firstNonBlank(
                        stringValue(modelConfig.get("model")),
                        stringValue(modelConfig.get("modelName")),
                        stringValue(modelConfig.get("providerModel")),
                        NO_DATA
                ),
                firstNonBlank(
                        stringValue(modelConfig.get("promptVersion")),
                        candidateVersion.map(ScenarioVersionDto::version).orElse(null),
                        NO_DATA
                ),
                pkg == null ? NO_DATA : firstNonBlank(pkg.title(), pkg.code(), NO_DATA),
                firstNonBlank(stringValue(modelConfig.get("environment")), NO_DATA),
                firstNonBlank(stringValue(modelConfig.get("owner")), stringValue(modelConfig.get("createdBy")), NO_DATA),
                firstNonBlank(stringValue(modelConfig.get("team")), NO_DATA)
        );
    }

    private List<BreadcrumbDto> breadcrumbs(ContextDto context) {
        return List.of(
                new BreadcrumbDto("Тестирование ИИ-агентов", "/ai-agent-testing", false),
                new BreadcrumbDto("Сценарии", "/ai-agent-testing/scenarios", false),
                new BreadcrumbDto(firstNonBlank(context.scenarioName(), "Сценарий"), null, false),
                new BreadcrumbDto("Сравнение с эталоном", null, true)
        );
    }

    private List<TabDto> tabs() {
        return List.of(
                new TabDto("overview", "Обзор", true, true, null),
                new TabDto("metrics", "Метрики", false, true, null),
                new TabDto("traces", "Трейсы", false, true, null),
                new TabDto("errors", "Ошибки", false, true, null),
                new TabDto("changes", "Изменения", false, true, null),
                new TabDto("statistics", "Статистика", false, true, null),
                new TabDto("logs", "Логи", false, true, null),
                new TabDto("cost", "Стоимость", false, true, null)
        );
    }

    private RunSideDto runSide(
            TestbenchRunDto run,
            ContextDto context,
            RunMetricsSnapshot snapshot,
            boolean baseline
    ) {
        return new RunSideDto(
                run.runId(),
                baseline ? "baseline" : "candidate",
                baseline ? "Эталон" : firstNonBlank(context.scenarioName(), context.agentTitle()),
                run.status(),
                run.verdict(),
                run.startedAt(),
                run.completedAt(),
                context.environment(),
                context.ownerName(),
                snapshot.totalScore(),
                snapshot.passRate(),
                snapshot.latencySeconds(),
                snapshot.estimatedCostUsd(),
                snapshot.totalTokens(),
                baseline
        );
    }

    private List<MetricRowDto> buildMetricRows(
            TestbenchRunDto candidate,
            Optional<TestbenchRunDto> baseline,
            List<CaseComparisonDto> caseComparisons
    ) {
        Map<String, MetricSource> candidateMetrics = metricSources(candidate);
        Map<String, MetricSource> baselineMetrics = baseline.map(this::metricSources).orElseGet(Map::of);
        Set<String> keys = new LinkedHashSet<>();
        keys.addAll(candidateMetrics.keySet());
        keys.addAll(baselineMetrics.keySet());
        PairedStats pairedScoreStats = pairedStats(caseComparisons);
        return keys.stream()
                .map(key -> metricRow(key, candidateMetrics.get(key), baselineMetrics.get(key),
                        "overall_score".equals(key) ? pairedScoreStats : null))
                .toList();
    }

    private MetricRowDto metricRow(String key, MetricSource candidate, MetricSource baseline, PairedStats pairedStats) {
        MetricSource source = candidate == null ? baseline : candidate;
        Double candidateValue = candidate == null ? null : candidate.value();
        Double baselineValue = baseline == null ? null : baseline.value();
        boolean statusMetric = "статус".equals(source.unit());
        Double delta = candidateValue == null || baselineValue == null ? null : round(candidateValue - baselineValue, 4);
        Double percentDelta = statusMetric || delta == null || baselineValue == null || Math.abs(baselineValue) < 0.000001
                ? null
                : round(delta * 100.0 / Math.abs(baselineValue), 2);
        String direction = direction(delta, source.lowerIsBetter());
        String severity = severity(direction, percentDelta, statusMetric);
        boolean comparable = candidateValue != null && baselineValue != null;
        return new MetricRowDto(
                key,
                source.label(),
                source.unit(),
                new MetricValueDto(candidateValue, candidate == null ? NO_DATA : candidate.display()),
                new MetricValueDto(baselineValue, baseline == null ? NO_DATA : baseline.display()),
                delta,
                formatDelta(source.unit(), delta, candidate, baseline),
                percentDelta,
                formatPercentDelta(percentDelta),
                pairedStats != null && pairedStats.available() ? pairedStats.confidenceInterval() : comparable ? "недоступен" : NO_DATA,
                pairedStats != null && pairedStats.available() ? pairedStats.pValue() : null,
                pairedStats != null && pairedStats.available() ? pairedStats.significanceLabel() : comparable ? "нет paired sample" : NO_DATA,
                direction,
                trend(direction),
                severity,
                source.lowerIsBetter()
        );
    }

    private Map<String, MetricSource> metricSources(TestbenchRunDto run) {
        Map<String, Object> metrics = safeMap(run.metrics());
        LinkedHashMap<String, MetricSource> sources = new LinkedHashMap<>();

        Double totalScore = normalizeScore(firstNumber(metrics, "totalScore", "qualityScore", "score"));
        putNumericMetric(sources, "overall_score", "Итоговый балл", "баллы", false, totalScore);
        putNumericMetric(sources, "check_pass_rate", "Доля успешных проверок", "%", false, passRate(run));

        Double durationSeconds = durationSeconds(run);
        if (durationSeconds != null) {
            String label = firstNumber(metrics, "p95LatencyMs", "latencyP95Ms", "latency_p95_ms", "latency_p95_seconds") == null
                    ? "Длительность выполнения"
                    : "Задержка p95";
            putNumericMetric(sources, "duration_seconds", label, "сек", true, durationSeconds);
        }

        Double cost = firstNumber(metrics, "estimatedCostUsd", "totalCostUsd", "costUsd", "cost_usd", "estimated_cost_usd", "cost");
        putNumericMetric(sources, "estimated_cost_usd", "Расчетная стоимость", "USD", true, cost);

        Integer totalTokens = totalTokens(metrics);
        putNumericMetric(sources, "total_tokens", "Всего токенов", "токены", true, totalTokens == null ? null : totalTokens.doubleValue());

        Double explicitCostPer1k = firstNumber(metrics, "costPer1k", "cost_per_1k", "costPer1kTokens", "cost_per_1k_tokens");
        Double costPer1k = explicitCostPer1k != null
                ? explicitCostPer1k
                : cost == null || totalTokens == null || totalTokens == 0 ? null : round(cost * 1000.0 / totalTokens, 5);
        putNumericMetric(sources, "cost_per_1k_tokens", "Стоимость / 1 тыс. токенов", "USD", true, costPer1k);

        if (run.trace() != null) {
            putNumericMetric(sources, "trace_event_count", "События трассы", "шт", false, (double) run.trace().size());
        }
        if (run.artifacts() != null) {
            putNumericMetric(sources, "artifact_count", "Артефакты запуска", "шт", false, (double) run.artifacts().size());
        }
        int parsedItems = parsedItemCount(run.parsedOutput());
        if (parsedItems > 0) {
            putNumericMetric(sources, "parsed_output_items", "Элементы ответа", "шт", false, (double) parsedItems);
        }

        putStatusMetric(sources, "run_status", "Статус выполнения", run.status());
        putStatusMetric(sources, "run_verdict", "Вердикт запуска", run.verdict());

        safeMap(run.metrics()).forEach((rawKey, rawValue) -> {
            Double value = asDouble(rawValue);
            if (value == null || isReservedMetricKey(rawKey)) {
                return;
            }
            String key = canonicalMetricKey(rawKey);
            MetricMetadata metadata = metricMetadata(key, rawKey);
            Double normalizedValue = normalizedMetricValue(metadata, value);
            putNumericMetric(sources, key, metadata.label(), metadata.unit(), metadata.lowerIsBetter(), normalizedValue);
        });

        safeList(run.qualityChecks()).stream()
                .sorted(Comparator.comparingInt(QualityCheckDto::sortOrder))
                .forEach(check -> putStatusMetric(
                        sources,
                        "check_" + canonicalMetricKey(firstNonBlank(check.code(), check.title(), "quality_check")),
                        firstNonBlank(check.title(), check.code(), "Проверка качества"),
                        check.status()
                ));

        return sources;
    }

    private void putNumericMetric(
            Map<String, MetricSource> sources,
            String key,
            String label,
            String unit,
            boolean lowerIsBetter,
            Double value
    ) {
        if (value == null) {
            return;
        }
        sources.putIfAbsent(key, new MetricSource(key, label, unit, lowerIsBetter, value, formatMetric(unit, value)));
    }

    private void putStatusMetric(Map<String, MetricSource> sources, String key, String label, String status) {
        if (status == null || status.isBlank()) {
            return;
        }
        sources.putIfAbsent(key, new MetricSource(key, label, "статус", false, statusScore(status), statusLabel(status)));
    }

    private RunMetricsSnapshot snapshot(TestbenchRunDto run) {
        Map<String, Object> metrics = safeMap(run.metrics());
        int totalChecks = safeList(run.qualityChecks()).size();
        long passedChecks = safeList(run.qualityChecks()).stream()
                .filter(check -> isPass(check.status()))
                .count();

        Double totalScore = normalizeScore(firstNumber(metrics, "totalScore", "qualityScore", "score"));
        Double passRate = totalChecks == 0 ? null : round(passedChecks * 100.0 / totalChecks, 2);
        Double latencySeconds = durationSeconds(run);
        Double cost = firstNumber(metrics, "estimatedCostUsd", "costUsd", "cost");
        Integer totalTokens = integerNumber(metrics, "totalTokens", "tokens");
        Double costPer1k = cost == null || totalTokens == null || totalTokens == 0
                ? null
                : round(cost * 1000.0 / totalTokens, 5);
        int parsedItems = parsedItemCount(run.parsedOutput());

        return new RunMetricsSnapshot(
                totalScore,
                passRate,
                latencySeconds,
                cost,
                totalTokens,
                costPer1k,
                parsedItems
        );
    }

    private List<AssertionTransitionDto> buildAssertions(TestbenchRunDto candidate, Optional<TestbenchRunDto> baseline) {
        Map<String, QualityCheckDto> candidateChecks = checkMap(candidate);
        Map<String, QualityCheckDto> baselineChecks = baseline.map(this::checkMap).orElseGet(Map::of);
        Set<String> codes = new LinkedHashSet<>();
        codes.addAll(baselineChecks.keySet());
        codes.addAll(candidateChecks.keySet());
        return codes.stream()
                .map(code -> assertion(code, baselineChecks.get(code), candidateChecks.get(code)))
                .sorted(Comparator
                        .comparing((AssertionTransitionDto item) -> transitionRank(item.transition()))
                        .thenComparing(AssertionTransitionDto::code))
                .limit(8)
                .toList();
    }

    private AssertionTransitionDto assertion(String code, QualityCheckDto baseline, QualityCheckDto candidate) {
        String baselineStatus = baseline == null ? "NO_DATA" : baseline.status();
        String candidateStatus = candidate == null ? "NO_DATA" : candidate.status();
        boolean baselinePass = isPass(baselineStatus);
        boolean candidatePass = isPass(candidateStatus);
        String transition;
        String tone;
        if (!baselinePass && candidatePass) {
            transition = "НЕ ПРОЙДЕНА -> ПРОЙДЕНА";
            tone = "success";
        } else if (baselinePass && !candidatePass) {
            transition = "ПРОЙДЕНА -> НЕ ПРОЙДЕНА";
            tone = "danger";
        } else if (!baselineStatus.equalsIgnoreCase(candidateStatus)) {
            transition = statusLabel(baselineStatus) + " -> " + statusLabel(candidateStatus);
            tone = "warning";
        } else {
            transition = candidatePass ? "ПРОЙДЕНА -> ПРОЙДЕНА" : statusLabel(candidateStatus) + " -> " + statusLabel(candidateStatus);
            tone = "neutral";
        }
        QualityCheckDto source = candidate != null ? candidate : baseline;
        return new AssertionTransitionDto(
                code,
                source == null ? humanize(code) : source.title(),
                baselineStatus,
                candidateStatus,
                transition,
                tone,
                !baselineStatus.equalsIgnoreCase(candidateStatus),
                source != null && source.blocking(),
                source == null ? null : source.summary()
        );
    }

    private RecommendationDto recommendation(
            List<MetricRowDto> metrics,
            List<AssertionTransitionDto> assertions,
            boolean baselineFound,
            TestbenchRunDto candidate,
            List<CaseComparisonDto> caseComparisons
    ) {
        Confidence confidence = confidence(metrics, caseComparisons, baselineFound);
        if (!baselineFound) {
            return new RecommendationDto(
                    "review_required",
                    "warning",
                    "Эталон не найден",
                    "Для сценария нет активного эталона. Кандидата можно сделать первым эталоном, если прогон завершен успешно и блокирующие проверки пройдены.",
                    "Сделать кандидата эталоном",
                    canPromote(candidate),
                    confidence.level(),
                    confidence.score(),
                    List.of("Нет эталонного запуска для автоматического сравнения")
            );
        }
        long degradedMetrics = metrics.stream()
                .filter(row -> "degraded".equals(row.direction()))
                .filter(row -> "danger".equals(row.severity()) || "warning".equals(row.severity()))
                .count();
        long blockingRegressions = assertions.stream()
                .filter(row -> "ПРОЙДЕНА -> НЕ ПРОЙДЕНА".equals(row.transition()))
                .filter(AssertionTransitionDto::blocking)
                .count();
        long improvements = metrics.stream().filter(row -> "improved".equals(row.direction())).count();
        boolean scoreNotWorse = metrics.stream()
                .filter(row -> "overall_score".equals(row.key()))
                .findFirst()
                .map(row -> row.absoluteDelta() == null || row.absoluteDelta() >= 0)
                .orElse(true);

        if (blockingRegressions > 0 || degradedMetrics >= 2) {
            return new RecommendationDto(
                    "reject",
                    "danger",
                    "Отклонить кандидата",
                    "Есть регрессии по ключевым метрикам или блокирующим проверкам. Кандидата не стоит продвигать в эталон без анализа.",
                    "Отклонить",
                    true,
                    confidence.level(),
                    confidence.score(),
                    List.of("Регрессии метрик: " + degradedMetrics, "Блокирующие переходы ПРОЙДЕНА -> НЕ ПРОЙДЕНА: " + blockingRegressions)
            );
        }
        if (scoreNotWorse && improvements > 0 && canPromote(candidate)) {
            return new RecommendationDto(
                    "promote",
                    "success",
                    "Сделать кандидата новым эталоном",
                    "Кандидат улучшает или сохраняет ключевые показатели при допустимых изменениях стоимости и задержки.",
                    "Сделать кандидата эталоном",
                    true,
                    confidence.level(),
                    confidence.score(),
                    List.of("Улучшенных метрик: " + improvements, "Блокирующих регрессий не найдено")
            );
        }
        return new RecommendationDto(
                "review_required",
                "warning",
                "Требуется ручное решение",
                "Метрики в целом стабильны, но автоматическое продвижение лучше подтвердить после просмотра ответов и проверок.",
                "Сделать кандидата эталоном",
                canPromote(candidate),
                confidence.level(),
                confidence.score(),
                List.of("Существенных регрессий не найдено", "Автоматическая уверенность недостаточна")
        );
    }

    private Confidence confidence(List<MetricRowDto> metrics, List<CaseComparisonDto> cases, boolean baselineFound) {
        double score = baselineFound ? 0.72 : 0.38;
        boolean hasPairedScores = safeList(cases).stream()
                .anyMatch(item -> item.matched() && item.candidateScore() != null && item.baselineScore() != null);
        if (hasPairedScores) {
            score += 0.18;
        }
        if (safeList(metrics).stream().anyMatch(metric -> metric.pValue() != null)) {
            score += 0.08;
        }
        if (safeList(metrics).stream().anyMatch(metric -> "нет paired sample".equals(metric.significanceLabel()))) {
            score -= 0.10;
        }
        score = Math.max(0.0, Math.min(0.98, score));
        String level = score >= 0.82 ? "высокая" : score >= 0.58 ? "средняя" : "низкая";
        return new Confidence(level, round(score, 2));
    }

    private ComparisonDetailsDto details(
            TestbenchRunDto candidate,
            Optional<TestbenchRunDto> baseline,
            Optional<ScenarioVersionDto> candidateVersion,
            Optional<ScenarioVersionDto> baselineVersion,
            List<MetricRowDto> metrics,
            List<CaseComparisonDto> caseComparisons
    ) {
        boolean hasCases = !safeList(caseComparisons).isEmpty();
        int candidateSize = hasCases
                ? (int) safeList(caseComparisons).stream().filter(row -> !"НЕТ ДАННЫХ".equals(row.candidateStatus())).count()
                : (int) metrics.stream().filter(row -> row.candidate().numeric() != null).count();
        int baselineSize = hasCases
                ? (int) safeList(caseComparisons).stream().filter(row -> !"НЕТ ДАННЫХ".equals(row.baselineStatus())).count()
                : (int) metrics.stream().filter(row -> row.baseline().numeric() != null).count();
        int matched = hasCases
                ? (int) safeList(caseComparisons).stream().filter(CaseComparisonDto::matched).count()
                : (int) metrics.stream()
                        .filter(row -> row.candidate().numeric() != null && row.baseline().numeric() != null)
                        .count();
        int unmatched = hasCases
                ? (int) safeList(caseComparisons).stream().filter(row -> !row.matched()).count()
                : (int) metrics.stream()
                        .filter(row -> row.candidate().numeric() == null || row.baseline().numeric() == null)
                        .count();
        boolean pairedStatsAvailable = metrics.stream().anyMatch(metric -> metric.pValue() != null);
        return new ComparisonDetailsDto(
                candidateSize,
                baselineSize,
                matched,
                unmatched,
                pairedStatsAvailable ? "Paired sample по сохраненным результатам кейсов" : "Сравнение сохраненных метрик запусков",
                baseline.isPresent()
                        ? pairedStatsAvailable ? "Не применялась: один paired sample" : "Не применялась: paired sample не сохранен"
                        : "Недоступна без эталона",
                hasCases ? "Сохраненный результат кейса" : "Сохраненная метрика или проверка качества",
                "По сценарию и агенту",
                "версия кандидата=" + candidateVersion.map(ScenarioVersionDto::version).orElse(NO_DATA)
                        + "; версия эталона=" + baselineVersion.map(ScenarioVersionDto::version).orElse(NO_DATA)
        );
    }

    private ResponsePreviewDto responsePreview(TestbenchRunDto candidate, Optional<TestbenchRunDto> baseline) {
        String candidateAnswer = truncate(firstNonBlank(candidate.rawModelOutput(), stringValue(candidate.parsedOutput())));
        String baselineAnswer = baseline.map(run -> truncate(firstNonBlank(run.rawModelOutput(), stringValue(run.parsedOutput())))).orElse("Эталон не найден");
        return new ResponsePreviewDto(
                "запуск:" + shortId(candidate.runId()),
                truncate(candidate.renderedPrompt()),
                candidateAnswer,
                baselineAnswer,
                baseline.map(run -> responseDifferenceCount(run, candidate)).orElse(0),
                "Первый доступный ответ",
                responseDiffSegments(candidateAnswer, baselineAnswer)
        );
    }

    private List<ResponseDiffSegmentDto> responseDiffSegments(String candidateAnswer, String baselineAnswer) {
        if (candidateAnswer == null || baselineAnswer == null || candidateAnswer.equals(baselineAnswer)) {
            return List.of(new ResponseDiffSegmentDto("equal", candidateAnswer, baselineAnswer));
        }
        List<String> candidateLines = splitComparableLines(candidateAnswer);
        List<String> baselineLines = splitComparableLines(baselineAnswer);
        int max = Math.max(candidateLines.size(), baselineLines.size());
        List<ResponseDiffSegmentDto> segments = new ArrayList<>();
        for (int index = 0; index < Math.min(max, 12); index++) {
            String candidateLine = index < candidateLines.size() ? candidateLines.get(index) : "";
            String baselineLine = index < baselineLines.size() ? baselineLines.get(index) : "";
            String type;
            if (candidateLine.equals(baselineLine)) {
                type = "equal";
            } else if (candidateLine.isBlank()) {
                type = "removed";
            } else if (baselineLine.isBlank()) {
                type = "added";
            } else {
                type = "changed";
            }
            segments.add(new ResponseDiffSegmentDto(type, candidateLine, baselineLine));
        }
        return segments;
    }

    private List<String> splitComparableLines(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        return value.lines()
                .map(String::trim)
                .filter(line -> !line.isBlank())
                .toList();
    }

    private List<FailedMetricDto> failedMetrics(List<MetricRowDto> metrics) {
        return metrics.stream()
                .filter(row -> "degraded".equals(row.direction()))
                .filter(row -> !"neutral".equals(row.severity()))
                .map(row -> new FailedMetricDto(
                        row.key(),
                        row.label(),
                        row.candidate().display(),
                        row.baseline().display(),
                        firstNonBlank(row.absoluteDeltaDisplay(), row.percentDeltaDisplay(), "-"),
                        row.severity()
                ))
                .limit(5)
                .toList();
    }

    private List<MetricDrillDownDto> metricDrillDown(
            List<MetricRowDto> metrics,
            List<AssertionTransitionDto> assertions,
            List<CaseComparisonDto> cases,
            TestbenchRunDto candidate,
            Optional<TestbenchRunDto> baseline
    ) {
        return safeList(metrics).stream()
                .filter(row -> !"neutral".equals(row.severity()) || "overall_score".equals(row.key()))
                .map(row -> new MetricDrillDownDto(
                        row.key(),
                        row.label(),
                        row.severity(),
                        drillDownReasons(row),
                        caseEvidence(row, cases),
                        relatedAssertions(row, assertions),
                        artifactRefs(candidate, baseline)
                ))
                .limit(8)
                .toList();
    }

    private List<String> drillDownReasons(MetricRowDto row) {
        List<String> reasons = new ArrayList<>();
        reasons.add("Кандидат: " + row.candidate().display() + ", эталон: " + row.baseline().display());
        reasons.add("Отклонение: " + firstNonBlank(row.absoluteDeltaDisplay(), row.percentDeltaDisplay(), "-"));
        reasons.add("Направление каталога: " + (row.lowerIsBetter() ? "меньше лучше" : "больше лучше"));
        if (row.pValue() == null) {
            reasons.add("Статистика недоступна без сохраненных парных числовых результатов кейсов");
        } else {
            reasons.add("Статистика: " + row.significanceLabel() + ", 95% ДИ " + row.confidenceInterval());
        }
        return reasons;
    }

    private List<CaseEvidenceDto> caseEvidence(MetricRowDto row, List<CaseComparisonDto> cases) {
        if (!"overall_score".equals(row.key())) {
            return safeList(cases).stream()
                    .filter(CaseComparisonDto::changed)
                    .limit(4)
                    .map(this::caseEvidence)
                    .toList();
        }
        return safeList(cases).stream()
                .filter(item -> item.changed() || item.candidateScore() != null && item.baselineScore() != null)
                .limit(6)
                .map(this::caseEvidence)
                .toList();
    }

    private CaseEvidenceDto caseEvidence(CaseComparisonDto item) {
        return new CaseEvidenceDto(
                item.caseKey(),
                item.title(),
                item.candidateStatus(),
                item.baselineStatus(),
                item.candidateScore(),
                item.baselineScore(),
                item.deltaDisplay(),
                item.severity()
        );
    }

    private List<String> relatedAssertions(MetricRowDto row, List<AssertionTransitionDto> assertions) {
        String metricKey = canonicalMetricKey(row.key());
        return safeList(assertions).stream()
                .filter(assertion -> assertion.changed() || canonicalMetricKey(assertion.code()).contains(metricKey) || metricKey.contains(canonicalMetricKey(assertion.code())))
                .map(assertion -> assertion.title() + " (" + assertion.transition() + ")")
                .limit(4)
                .toList();
    }

    private List<String> artifactRefs(TestbenchRunDto candidate, Optional<TestbenchRunDto> baseline) {
        List<String> refs = new ArrayList<>();
        safeList(candidate.artifacts()).stream()
                .limit(2)
                .forEach(artifact -> refs.add("кандидат:" + artifact.title()));
        baseline.ifPresent(run -> safeList(run.artifacts()).stream()
                .limit(2)
                .forEach(artifact -> refs.add("эталон:" + artifact.title())));
        return refs;
    }

    private BaselineFreshnessDto baselineFreshness(
            TestbenchRunDto candidate,
            Optional<TestbenchRunDto> baseline,
            Optional<ScenarioVersionDto> candidateVersion,
            Optional<ScenarioVersionDto> baselineVersion,
            ContextDto context
    ) {
        if (baseline.isEmpty()) {
            return new BaselineFreshnessDto(
                    "missing",
                    "Эталон не задан",
                    "Для сценария нет активного эталона, поэтому свежесть оценить нельзя.",
                    0,
                    false,
                    false,
                    false,
                    List.of("Нет эталонного запуска")
            );
        }
        TestbenchRunDto baselineRun = baseline.get();
        long ageDays = baselineRun.startedAt() == null || candidate.startedAt() == null
                ? 0
                : Math.max(0, Duration.between(baselineRun.startedAt(), candidate.startedAt()).toDays());
        String candidateVersionText = candidateVersion.map(ScenarioVersionDto::version).orElse(null);
        String baselineVersionText = baselineVersion.map(ScenarioVersionDto::version).orElse(null);
        String candidateModel = modelName(candidateVersion, candidate);
        String baselineModel = modelName(baselineVersion, baselineRun);
        boolean promptChanged = candidateVersionText != null && baselineVersionText != null && !candidateVersionText.equals(baselineVersionText);
        boolean modelChanged = candidateModel != null && baselineModel != null && !candidateModel.equalsIgnoreCase(baselineModel);
        boolean datasetChanged = false;
        List<String> reasons = new ArrayList<>();
        if (ageDays > 30) {
            reasons.add("Эталон старше 30 дней");
        }
        if (promptChanged) {
            reasons.add("Версия промпта изменилась: " + baselineVersionText + " -> " + candidateVersionText);
        }
        if (modelChanged) {
            reasons.add("Модель изменилась: " + baselineModel + " -> " + candidateModel);
        }
        if (reasons.isEmpty()) {
            reasons.add("Эталон соответствует текущему сценарию, модели и версии промпта");
        }
        String status = promptChanged || modelChanged || ageDays > 45 ? "review_required" : ageDays > 21 ? "aging" : "fresh";
        String label = switch (status) {
            case "review_required" -> "Требует пересмотра";
            case "aging" -> "Устаревает";
            default -> "Актуален";
        };
        String message = "Возраст эталона: " + ageDays + " дн.; сценарий: " + firstNonBlank(context.scenarioName(), NO_DATA);
        return new BaselineFreshnessDto(status, label, message, ageDays, promptChanged, modelChanged, datasetChanged, reasons);
    }

    private String modelName(Optional<ScenarioVersionDto> version, TestbenchRunDto run) {
        Map<String, Object> modelConfig = new LinkedHashMap<>();
        version.map(ScenarioVersionDto::modelConfig).ifPresent(modelConfig::putAll);
        modelConfig.putAll(safeMap(run.metrics()));
        return firstNonBlank(
                stringValue(modelConfig.get("model")),
                stringValue(modelConfig.get("modelName")),
                stringValue(modelConfig.get("providerModel"))
        );
    }

    private Mono<List<AuditEventDto>> auditEvents(TestbenchRunDto candidate, Optional<TestbenchRunDto> baseline) {
        List<AuditEventDto> fallback = baselineAuditTrail(candidate, baseline);
        BaselineDto activeBaseline = firstNonNull(
                candidate.baseline(),
                baseline.map(TestbenchRunDto::baseline).orElse(null)
        );
        if (activeBaseline == null || activeBaseline.id() == null) {
            return Mono.just(fallback);
        }
        try {
            var events = auditService.getAuditEvents("agent_testbench_baseline", activeBaseline.id(), 8);
            if (events == null) {
                return Mono.just(fallback);
            }
            return events.map(this::auditEvent)
                    .collectList()
                    .map(items -> items.isEmpty() ? fallback : items)
                    .onErrorReturn(fallback);
        } catch (RuntimeException ignored) {
            return Mono.just(fallback);
        }
    }

    private AuditEventDto auditEvent(AgentOpsAuditEventResponse event) {
        return new AuditEventDto(
                event.action(),
                firstNonBlank(event.actor(), "system"),
                event.createdAt(),
                auditSummary(event),
                safeMap(event.details())
        );
    }

    private String auditSummary(AgentOpsAuditEventResponse event) {
        Object summary = safeMap(event.details()).get("summary");
        if (summary != null && !String.valueOf(summary).isBlank()) {
            return String.valueOf(summary);
        }
        return switch (firstNonBlank(event.action(), "")) {
            case "baseline_promoted" -> "Эталон принят и зафиксирован в истории аудита";
            case "baseline_replaced" -> "Эталон заменен";
            case "baseline_rejected" -> "Кандидат отклонен";
            default -> "Событие аудита эталона: " + firstNonBlank(event.action(), "неизвестно");
        };
    }

    private List<AuditEventDto> baselineAuditTrail(TestbenchRunDto candidate, Optional<TestbenchRunDto> baseline) {
        BaselineDto activeBaseline = firstNonNull(
                candidate.baseline(),
                baseline.map(TestbenchRunDto::baseline).orElse(null)
        );
        if (activeBaseline == null) {
            return List.of(new AuditEventDto(
                    "baseline_missing",
                    "system",
                    OffsetDateTime.now(),
                    "Активный эталон для сценария не найден",
                    Map.of("candidateRunId", candidate.runId().toString())
            ));
        }
        return List.of(new AuditEventDto(
                "baseline_promoted",
                firstNonBlank(activeBaseline.approvedBy(), "system"),
                activeBaseline.approvedAt(),
                "Эталон " + activeBaseline.baselineVersion() + " принят для сценария",
                Map.of(
                        "baselineId", activeBaseline.id().toString(),
                        "baselineRunId", activeBaseline.runId().toString(),
                        "scenarioId", String.valueOf(activeBaseline.scenarioId())
                )
        ));
    }

    private ScoreDistributionDto scoreDistribution(
            List<TestbenchRunDto> history,
            TestbenchRunDto candidate,
            Optional<TestbenchRunDto> baseline
    ) {
        List<TestbenchRunDto> runs = comparableRuns(history, candidate, baseline);
        UUID baselineRunId = baseline.map(TestbenchRunDto::runId).orElse(null);
        List<Double> candidateScores = runs.stream()
                .filter(run -> baselineRunId == null || !baselineRunId.equals(run.runId()))
                .map(run -> snapshot(run).totalScore())
                .filter(score -> score != null)
                .toList();
        List<Double> baselineScores = runs.stream()
                .filter(run -> baselineRunId != null && baselineRunId.equals(run.runId()))
                .map(run -> snapshot(run).totalScore())
                .filter(score -> score != null)
                .toList();
        return new ScoreDistributionDto(
                distribution(candidateScores),
                distribution(baselineScores)
        );
    }

    private List<TestbenchRunDto> comparableRuns(
            List<TestbenchRunDto> history,
            TestbenchRunDto candidate,
            Optional<TestbenchRunDto> baseline
    ) {
        LinkedHashMap<UUID, TestbenchRunDto> runs = new LinkedHashMap<>();
        safeList(history).forEach(run -> {
            if (run.runId() != null) {
                runs.put(run.runId(), run);
            }
        });
        if (candidate.runId() != null) {
            runs.put(candidate.runId(), candidate);
        }
        baseline.ifPresent(run -> {
            if (run.runId() != null) {
                runs.put(run.runId(), run);
            }
        });
        return List.copyOf(runs.values());
    }

    private List<DistributionPointDto> distribution(List<Double> scores) {
        if (scores.isEmpty()) {
            return List.of();
        }
        int[] counts = new int[11];
        for (Double score : scores) {
            int bucket = (int) Math.floor(Math.max(0, Math.min(100, score)) / 10.0);
            counts[Math.min(bucket, 10)]++;
        }
        List<DistributionPointDto> points = new ArrayList<>();
        for (int index = 0; index < counts.length; index++) {
            points.add(new DistributionPointDto(String.valueOf(index * 10), round((double) counts[index] / scores.size(), 3)));
        }
        return points;
    }

    private List<ScoreHistoryPointDto> scoreHistory(List<TestbenchRunDto> history, UUID candidateRunId, UUID baselineRunId) {
        List<ScoreHistoryPointDto> points = new ArrayList<>();
        safeList(history).stream()
                .sorted(Comparator.comparing(TestbenchRunDto::startedAt, Comparator.nullsLast(Comparator.naturalOrder())))
                .forEach(run -> {
                    Double score = snapshot(run).totalScore();
                    if (score != null) {
                        points.add(new ScoreHistoryPointDto(
                                run.runId(),
                                run.startedAt(),
                                score,
                                run.verdict(),
                                run.runId().equals(candidateRunId),
                                baselineRunId != null && run.runId().equals(baselineRunId)
                        ));
                    }
                });
        return points;
    }

    private List<ActionDto> actions(TestbenchRunDto candidate, Optional<TestbenchRunDto> baseline, RecommendationDto recommendation) {
        String diagnosticsPath = "/ai-agent-testing/runs/" + candidate.runId() + "/diagnostics"
                + baseline.map(run -> "?baselineRunId=" + run.runId()).orElse("");
        return List.of(
                new ActionDto("promote", "Сделать кандидата эталоном", "primary",
                        canPromote(candidate) && recommendation.primaryActionEnabled(),
                        null,
                        canPromote(candidate) ? null : "Продвигать можно только успешный завершенный прогон без блокирующих проверок"),
                new ActionDto("reject", "Отклонить", "danger", true, null, null),
                new ActionDto("rerun", "Запустить повторно", "secondary", true, null, null),
                new ActionDto("open_inspector", "Открыть инспектор", "secondary", true,
                        "/agentops/run-inspector?runId=" + candidate.runId(), null),
                new ActionDto("open_diagnostics", "Открыть диагностику", "secondary", true,
                        diagnosticsPath, null)
        );
    }

    private PageStateDto pageState(TestbenchRunDto candidate, Optional<TestbenchRunDto> baseline, Optional<UUID> resolvedBaselineRunId) {
        List<String> warnings = new ArrayList<>();
        if (baseline.isEmpty()) {
            warnings.add(resolvedBaselineRunId.isPresent()
                    ? "Эталонный запуск указан, но не найден"
                    : "Для сценария нет активного эталона");
        }
        if (!"COMPLETED".equalsIgnoreCase(candidate.status())) {
            warnings.add("Кандидат еще не завершен, часть метрик может быть неполной");
        }
        return new PageStateDto(
                baseline.isPresent() ? "ready" : "no_baseline",
                baseline.isPresent(),
                true,
                isTerminal(candidate.status()),
                warnings,
                Map.of("candidateRunId", candidate.runId().toString())
        );
    }

    private PromotionResultDto promotionResult(BaselineDto baseline) {
        return new PromotionResultDto(
                baseline.id(),
                baseline.runId(),
                baseline.baselineVersion(),
                baseline.status(),
                baseline.approvedBy(),
                baseline.approvedAt()
        );
    }

    private Map<String, QualityCheckDto> checkMap(TestbenchRunDto run) {
        return safeList(run.qualityChecks()).stream()
                .collect(Collectors.toMap(
                        check -> normalizeKey(check.code()),
                        Function.identity(),
                        (left, right) -> left,
                        LinkedHashMap::new
                ));
    }

    private Double passRate(TestbenchRunDto run) {
        List<QualityCheckDto> checks = safeList(run.qualityChecks());
        if (checks.isEmpty()) {
            return null;
        }
        long passed = checks.stream().filter(check -> isPass(check.status())).count();
        return round(passed * 100.0 / checks.size(), 2);
    }

    private Integer totalTokens(Map<String, Object> metrics) {
        Integer totalTokens = integerNumber(metrics, "totalTokens", "total_tokens", "tokens");
        if (totalTokens != null) {
            return totalTokens;
        }
        Integer promptTokens = integerNumber(metrics, "promptTokens", "inputTokens", "prompt_tokens", "input_tokens");
        Integer completionTokens = integerNumber(metrics, "completionTokens", "outputTokens", "completion_tokens", "output_tokens");
        return promptTokens == null || completionTokens == null ? null : promptTokens + completionTokens;
    }

    private Double durationSeconds(TestbenchRunDto run) {
        Map<String, Object> metrics = safeMap(run.metrics());
        Double seconds = firstNumber(metrics,
                "durationSeconds",
                "latencySeconds",
                "p95LatencySeconds",
                "latencyP95Seconds",
                "duration_seconds",
                "latency_seconds",
                "latency_p95_seconds"
        );
        if (seconds != null) {
            return round(seconds, 3);
        }
        Double milliseconds = firstNumber(metrics,
                "durationMs",
                "latencyMs",
                "p95LatencyMs",
                "latencyP95Ms",
                "duration_ms",
                "latency_ms",
                "latency_p95_ms"
        );
        return milliseconds == null ? durationFromTimestamps(run) : round(milliseconds / 1000.0, 3);
    }

    private boolean isReservedMetricKey(String rawKey) {
        String key = canonicalMetricKey(rawKey);
        return switch (key) {
            case "total_score", "quality_score", "score",
                 "duration_ms", "duration_seconds", "duration",
                 "latency_ms", "latency_seconds",
                 "p95_latency_ms", "p95_latency_seconds",
                 "latency_p95_ms", "latency_p95_seconds",
                 "estimated_cost_usd", "total_cost_usd", "cost_usd", "cost",
                 "total_tokens", "tokens", "prompt_tokens", "input_tokens", "completion_tokens", "output_tokens",
                 "cost_per_1k", "cost_per_1k_tokens",
                 "model", "model_name", "provider_model", "prompt_version", "environment", "owner", "created_by", "team",
                 "p_value", "pvalue", "ci", "confidence_interval", "confidence_interval_low", "confidence_interval_high" -> true;
            default -> false;
        };
    }

    private MetricMetadata metricMetadata(String key, String rawKey) {
        return new MetricMetadata(metricLabel(key, rawKey), metricUnit(key), lowerIsBetterMetric(key));
    }

    private String metricLabel(String key, String rawKey) {
        return switch (key) {
            case "hallucination_risk", "hallucination_rate" -> "Риск галлюцинаций";
            case "schema_validity" -> "Валидность схемы";
            case "trace_completeness" -> "Полнота трассировки";
            case "safety_score" -> "Оценка безопасности";
            case "toxicity_rate" -> "Токсичность";
            case "error_rate" -> "Доля ошибок";
            case "failure_rate" -> "Доля сбоев";
            case "accuracy" -> "Точность";
            case "precision" -> "Precision";
            case "recall" -> "Recall";
            case "f1", "f1_score" -> "F1";
            case "confidence" -> "Уверенность";
            case "determinism" -> "Детерминизм";
            default -> humanizeMetricKey(rawKey);
        };
    }

    private String metricUnit(String key) {
        if (containsAny(key, "cost", "usd")) {
            return "USD";
        }
        if (containsAny(key, "token")) {
            return "токены";
        }
        if (containsAny(key, "ms", "millis")) {
            return "мс";
        }
        if (containsAny(key, "latency", "duration", "seconds")) {
            return "сек";
        }
        if (containsAny(key, "rate", "ratio", "percent", "percentage", "validity", "coverage", "accuracy", "precision", "recall", "score", "risk", "confidence", "determinism")) {
            return "%";
        }
        if (containsAny(key, "count", "items", "events", "artifacts")) {
            return "шт";
        }
        return "значение";
    }

    private boolean lowerIsBetterMetric(String key) {
        return containsAny(key, "latency", "duration", "cost", "risk", "error", "failure", "violation", "timeout", "toxic");
    }

    private Double normalizedMetricValue(MetricMetadata metadata, Double value) {
        if ("%".equals(metadata.unit()) && value >= 0.0 && value <= 1.0) {
            return round(value * 100.0, 2);
        }
        return round(value, 4);
    }

    private String canonicalMetricKey(String value) {
        if (value == null || value.isBlank()) {
            return "metric";
        }
        String withUnderscores = value
                .replaceAll("([a-z0-9])([A-Z])", "$1_$2")
                .replaceAll("[^A-Za-z0-9]+", "_")
                .replaceAll("_+", "_")
                .replaceAll("^_|_$", "");
        return withUnderscores.toLowerCase(Locale.ROOT);
    }

    private String humanizeMetricKey(String value) {
        String normalized = canonicalMetricKey(value).replace('_', ' ').trim();
        if (normalized.isBlank()) {
            return "Метрика";
        }
        return normalized.substring(0, 1).toUpperCase(Locale.ROOT) + normalized.substring(1);
    }

    private Double statusScore(String status) {
        if (isPass(status) || containsAny(status, "COMPLETED")) {
            return 1.0;
        }
        if (containsAny(status, "WARN", "WARNING")) {
            return 0.5;
        }
        if (containsAny(status, "FAIL", "FAILED", "ERROR", "CANCELLED", "CANCELED")) {
            return 0.0;
        }
        if (containsAny(status, "RUNNING", "PENDING", "QUEUED", "IN_PROGRESS")) {
            return 0.25;
        }
        return null;
    }

    private int parsedItemCount(Map<String, Object> parsedOutput) {
        Map<String, Object> output = safeMap(parsedOutput);
        for (String key : List.of("testCases", "items", "draftItems", "results")) {
            Object value = output.get(key);
            if (value instanceof List<?> list) {
                return list.size();
            }
        }
        return output.isEmpty() ? 0 : output.size();
    }

    private int responseDifferenceCount(TestbenchRunDto baseline, TestbenchRunDto candidate) {
        int diff = 0;
        if (!firstNonBlank(baseline.verdict(), "").equalsIgnoreCase(firstNonBlank(candidate.verdict(), ""))) {
            diff++;
        }
        diff += Math.abs(parsedItemCount(candidate.parsedOutput()) - parsedItemCount(baseline.parsedOutput()));
        Map<String, QualityCheckDto> baselineChecks = checkMap(baseline);
        Map<String, QualityCheckDto> candidateChecks = checkMap(candidate);
        for (String code : candidateChecks.keySet()) {
            String left = Optional.ofNullable(baselineChecks.get(code)).map(QualityCheckDto::status).orElse("");
            String right = Optional.ofNullable(candidateChecks.get(code)).map(QualityCheckDto::status).orElse("");
            if (!left.equalsIgnoreCase(right)) {
                diff++;
            }
        }
        return diff;
    }

    private boolean canPromote(TestbenchRunDto run) {
        return "COMPLETED".equalsIgnoreCase(run.status())
                && "PASS".equalsIgnoreCase(run.verdict())
                && safeList(run.qualityChecks()).stream().noneMatch(check -> check.blocking() && !isPass(check.status()));
    }

    private boolean isTerminal(String status) {
        return containsAny(status, "COMPLETED", "FAILED", "CANCELLED", "CANCELED");
    }

    private boolean isPass(String status) {
        return containsAny(status, "PASS", "PASSED", "SUCCESS", "OK");
    }

    private String direction(Double delta, boolean lowerIsBetter) {
        if (delta == null || Math.abs(delta) < 0.000001) {
            return "flat";
        }
        boolean improved = lowerIsBetter ? delta < 0 : delta > 0;
        return improved ? "improved" : "degraded";
    }

    private String severity(String direction, Double percentDelta, boolean statusMetric) {
        if ("improved".equals(direction)) {
            return "success";
        }
        if ("degraded".equals(direction)) {
            if (statusMetric) {
                return "danger";
            }
            double magnitude = percentDelta == null ? 0.0 : Math.abs(percentDelta);
            return magnitude >= 10.0 ? "danger" : "warning";
        }
        return "neutral";
    }

    private String trend(String direction) {
        return switch (direction) {
            case "improved" -> "up";
            case "degraded" -> "down";
            default -> "flat";
        };
    }

    private String formatMetric(String unit, Double value) {
        if (value == null) {
            return NO_DATA;
        }
        return switch (unit) {
            case "%" -> formatFixed(value, 1) + "%";
            case "сек" -> formatFixed(value, 2) + "с";
            case "мс" -> formatFixed(value, 0) + "мс";
            case "USD" -> "$" + formatFixed(value, 4);
            case "токены", "шт" -> formatFixed(value, 0);
            default -> formatFixed(value, 2);
        };
    }

    private String formatDelta(String unit, Double delta, MetricSource candidate, MetricSource baseline) {
        if (delta == null) {
            return "-";
        }
        if ("статус".equals(unit)) {
            if (candidate == null || baseline == null || candidate.display().equalsIgnoreCase(baseline.display())) {
                return "без изменений";
            }
            return baseline.display() + " -> " + candidate.display();
        }
        String prefix = signed(delta);
        if ("%".equals(unit)) {
            return prefix + "pp";
        }
        if ("сек".equals(unit)) {
            return prefix + "с";
        }
        if ("мс".equals(unit)) {
            return signed(delta, 0) + "мс";
        }
        if ("USD".equals(unit)) {
            return (delta >= 0 ? "+$" : "-$") + formatFixed(Math.abs(delta), 4);
        }
        if ("токены".equals(unit) || "шт".equals(unit)) {
            return signed(delta, 0);
        }
        return prefix;
    }

    private String formatPercentDelta(Double value) {
        return value == null ? "-" : signed(value) + "%";
    }

    private String signed(Double value) {
        return signed(value, Math.abs(value) < 1 ? 3 : 2);
    }

    private String signed(Double value, int digits) {
        if (value == null) {
            return "-";
        }
        return (value >= 0 ? "+" : "") + formatFixed(value, digits);
    }

    private String formatFixed(Double value, int digits) {
        return String.format(Locale.US, "%." + digits + "f", value);
    }

    private Double firstNumber(Map<String, Object> map, String... keys) {
        for (String key : keys) {
            Object value = map.get(key);
            Double parsed = asDouble(value);
            if (parsed != null) {
                return parsed;
            }
        }
        return null;
    }

    private Integer integerNumber(Map<String, Object> map, String... keys) {
        Double value = firstNumber(map, keys);
        return value == null ? null : value.intValue();
    }

    private Double asDouble(Object value) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Double.parseDouble(text);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private Double durationFromTimestamps(TestbenchRunDto run) {
        if (run.startedAt() == null || run.completedAt() == null) {
            return null;
        }
        return round(Duration.between(run.startedAt(), run.completedAt()).toMillis() / 1000.0, 3);
    }

    private Double normalizeScore(Double value) {
        if (value == null) {
            return null;
        }
        return round(value <= 1.0 ? value * 100.0 : value, 2);
    }

    private Double round(Double value, int scale) {
        if (value == null) {
            return null;
        }
        double factor = Math.pow(10, scale);
        return Math.round(value * factor) / factor;
    }

    private String agentTitle(String agentName) {
        return agentRegistryService.getAllAgents().stream()
                .filter(agent -> agent.name().equals(agentName))
                .findFirst()
                .map(AgentDefinition::description)
                .filter(description -> !description.isBlank())
                .orElseGet(() -> humanize(agentName));
    }

    private String humanize(String value) {
        if (value == null || value.isBlank()) {
            return "Агент";
        }
        String normalized = value.replace('_', ' ').replace('-', ' ').trim();
        return normalized.substring(0, 1).toUpperCase(Locale.ROOT) + normalized.substring(1);
    }

    private String shortId(UUID value) {
        if (value == null) {
            return "";
        }
        String text = value.toString();
        return text.substring(0, Math.min(8, text.length()));
    }

    private String normalizeKey(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }

    private String normalizeCaseKey(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private boolean containsAny(String value, String... needles) {
        String normalized = normalizeKey(value);
        for (String needle : needles) {
            if (normalized.contains(needle.toUpperCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    private String truncate(String value) {
        if (value == null || value.isBlank()) {
            return NO_DATA;
        }
        String normalized = value.trim();
        return normalized.length() <= SNIPPET_LIMIT
                ? normalized
                : normalized.substring(0, SNIPPET_LIMIT) + "...";
    }

    private String statusLabel(String status) {
        if (isPass(status)) {
            return "ПРОЙДЕНА";
        }
        if (containsAny(status, "COMPLETED")) {
            return "ЗАВЕРШЕН";
        }
        if (containsAny(status, "RUNNING", "IN_PROGRESS")) {
            return "В РАБОТЕ";
        }
        if (containsAny(status, "PENDING", "QUEUED")) {
            return "ОЖИДАЕТ";
        }
        if (containsAny(status, "FAIL", "FAILED", "ERROR")) {
            return "НЕ ПРОЙДЕНА";
        }
        if (containsAny(status, "WARN", "WARNING")) {
            return "С ПРЕДУПРЕЖДЕНИЕМ";
        }
        if (containsAny(status, "NO_DATA")) {
            return "НЕТ ДАННЫХ";
        }
        return status == null || status.isBlank() ? NO_DATA : status.toUpperCase(Locale.ROOT);
    }

    private int transitionRank(String transition) {
        return switch (transition) {
            case "ПРОЙДЕНА -> НЕ ПРОЙДЕНА" -> 0;
            case "НЕ ПРОЙДЕНА -> ПРОЙДЕНА" -> 1;
            case "ПРОЙДЕНА -> ПРОЙДЕНА" -> 3;
            default -> 2;
        };
    }

    private double tCritical95(int degreesOfFreedom) {
        if (degreesOfFreedom <= 1) return 12.706;
        if (degreesOfFreedom == 2) return 4.303;
        if (degreesOfFreedom == 3) return 3.182;
        if (degreesOfFreedom == 4) return 2.776;
        if (degreesOfFreedom == 5) return 2.571;
        if (degreesOfFreedom <= 10) return 2.228;
        if (degreesOfFreedom <= 20) return 2.086;
        if (degreesOfFreedom <= 30) return 2.042;
        return 1.96;
    }

    private double normalCdf(double value) {
        return 0.5 * (1.0 + erf(value / Math.sqrt(2.0)));
    }

    private double erf(double value) {
        double sign = value < 0 ? -1.0 : 1.0;
        double x = Math.abs(value);
        double t = 1.0 / (1.0 + 0.3275911 * x);
        double y = 1.0 - (((((1.061405429 * t - 1.453152027) * t) + 1.421413741) * t - 0.284496736) * t + 0.254829592) * t * Math.exp(-x * x);
        return sign * y;
    }

    private Map<String, Object> safeMap(Map<String, Object> map) {
        return map == null ? Map.of() : map;
    }

    private <T> List<T> safeList(List<T> list) {
        return list == null ? List.of() : list;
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

    private String stringValue(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private record ScenarioContext(
            ScenarioPackageDto scenarioPackage,
            ScenarioDto scenario
    ) {
    }

    private record RunMetricsSnapshot(
            Double totalScore,
            Double passRate,
            Double latencySeconds,
            Double estimatedCostUsd,
            Integer totalTokens,
            Double costPer1k,
            int sampleSize
    ) {
    }

    private record MetricSource(
            String key,
            String label,
            String unit,
            boolean lowerIsBetter,
            Double value,
            String display
    ) {
    }

    private record MetricMetadata(
            String label,
            String unit,
            boolean lowerIsBetter
    ) {
    }

    private record PairedStats(
            boolean available,
            String confidenceInterval,
            Double pValue,
            String significanceLabel
    ) {
        static PairedStats unavailable() {
            return new PairedStats(false, null, null, null);
        }
    }

    private record Confidence(
            String level,
            Double score
    ) {
    }
}
