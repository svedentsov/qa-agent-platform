package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.ReviewerInputRequest;
import com.svedentsov.qa.agentops.api.dto.request.SignalCoverageMatrixQuery;
import com.svedentsov.qa.agentops.api.dto.response.SignalCoverageMatrixResponse;
import com.svedentsov.qa.agentops.domain.metrics.repository.SignalCoverageMatrixReadRepository;
import com.svedentsov.qa.agentops.domain.metrics.repository.SignalCoverageMatrixReadRepository.CatalogSignalRow;
import com.svedentsov.qa.agentops.domain.metrics.repository.SignalCoverageMatrixReadRepository.RunRow;
import com.svedentsov.qa.agentops.domain.metrics.repository.SignalCoverageMatrixReadRepository.RuntimeSignalRow;
import com.svedentsov.qa.agentops.domain.runinspector.entity.AgentOpsRunSignalValue;
import com.svedentsov.qa.agent.registry.AgentRegistryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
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
public class SignalCoverageMatrixService {

    private static final int DEFAULT_LOOKBACK_DAYS = 7;
    private static final int DEFAULT_LIMIT = 5_000;
    private static final int MAX_LIMIT = 20_000;
    private static final int RELATED_RUN_LIMIT = 8;
    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);
    private static final BigDecimal WARNING_BAND_POINTS = BigDecimal.valueOf(15);

    private static final Set<String> VALID_REVIEWER_DECISIONS = Set.of(
            "accepted",
            "rejected",
            "needs_changes",
            "overridden"
    );

    private static final List<CategorySpec> CATEGORIES = List.of(
            new CategorySpec("llm_telemetry", "Телеметрия языковой модели", "Телеметрия промптов, ответов и использования модели.", new BigDecimal("95"),
                    List.of("prompt_tokens", "completion_tokens", "total_tokens", "input_tokens", "output_tokens", "prompt_log_count", "prompt_response_pair_count")),
            new CategorySpec("tool_calls", "Вызовы инструментов", "Сигналы вызовов инструментов, ошибок, таймаутов и повторов.", new BigDecimal("95"),
                    List.of("tool_call_count", "tool_calls_count", "tool_error_count", "timeout_count", "retry_count")),
            new CategorySpec("scenario_results", "Результаты сценариев", "Сигналы сценариев, проверок и результатов CI/CD.", new BigDecimal("90"),
                    List.of("scenario_pass_flag", "assertion_fail_count", "cicd_total_tests", "cicd_passed_tests", "cicd_failed_tests", "cicd_success_flag")),
            new CategorySpec("traceability_links", "Связи трассируемости", "Связи с требованиями и доказательствами для трассируемости запуска.", new BigDecimal("90"),
                    List.of("requirement_link_count", "expected_link_count", "evidence_link_count")),
            new CategorySpec("retrieval_logs", "Логи поиска", "Сигналы качества поиска и трассировки обоснования ответа.", new BigDecimal("85"),
                    List.of("retrieval_precision_at_5", "retrieval_precision", "retrieval_precision_at_k")),
            new CategorySpec("reviewer_input", "Ввод ревьюера", "Сигналы вердикта, комментария и оценки от человека.", new BigDecimal("80"),
                    List.of("reviewer_decision", "reviewer_comment", "reviewer_score", "reviewer_id", "reviewed_at")),
            new CategorySpec("cost_data", "Данные о стоимости", "Сигналы стоимости и нормализации затрат.", new BigDecimal("90"),
                    List.of("total_cost_usd", "cost_usd", "cost_per_run", "cost_per_1k_tokens")),
            new CategorySpec("latency_data", "Данные о задержках", "Сигналы задержки запуска и времени ответа.", new BigDecimal("90"),
                    List.of("latency_ms", "latency_sec", "response_time", "cicd_duration_ms")),
            new CategorySpec("security_events", "События безопасности", "Сигналы политик, галлюцинаций, PII и неподтвержденных утверждений.", new BigDecimal("95"),
                    List.of("policy_violation_flag", "hallucination_flag", "pii_exposure_flag", "unsupported_claim_count")),
            new CategorySpec("baseline_comparison", "Сравнение с базовой линией", "Сигналы отклонения от базовой линии и вариативности повторных запусков.", new BigDecimal("90"),
                    List.of("baseline_diff_score", "rerun_variance", "baseline_cost_delta_percent"))
    );

    private final SignalCoverageMatrixReadRepository readRepository;
    private final RunInspectorRuntimePersistenceService runtimePersistenceService;
    private final AgentOpsAuditService auditService;
    private final SourceDataCollectionService sourceDataCollectionService;
    private final SourceHealthService sourceHealthService;
    private final AgentOpsJsonService jsonService;
    private final AgentRegistryService agentRegistryService;
    private final AgentOpsActorResolver actorResolver;

    public Mono<SignalCoverageMatrixResponse> getMatrix(SignalCoverageMatrixQuery query) {
        NormalizedQuery normalized = normalizeQuery(query);
        SignalCoverageMatrixQuery repositoryQuery = withoutAgentLevelFilter(query);
        int repositoryLimit = hasText(query == null ? null : query.agentLevel()) ? MAX_LIMIT : normalized.limit();
        Mono<List<RunRow>> runsMono = readRepository
                .findRuns(repositoryQuery, normalized.periodStart(), normalized.periodEnd(), repositoryLimit)
                .collectList()
                .map(this::resolveRunLevels)
                .map(runs -> filterRunsByAgentLevel(runs, query == null ? null : query.agentLevel(), normalized.limit()));
        Mono<List<CatalogSignalRow>> catalogMono = readRepository.findCatalogSignals().collectList();

        return runsMono.zipWith(catalogMono)
                .flatMap(tuple -> {
                    List<RunRow> runs = tuple.getT1();
                    List<CatalogSignalRow> catalogRows = tuple.getT2();
                    UUID[] runIds = runs.stream()
                            .map(RunRow::runId)
                            .filter(Objects::nonNull)
                            .distinct()
                            .toArray(UUID[]::new);
                    return readRepository.findRuntimeSignals(runIds)
                            .collectList()
                            .map(runtimeSignals -> buildResponse(normalized, runs, runtimeSignals, catalogRows));
                });
    }

    private SignalCoverageMatrixQuery withoutAgentLevelFilter(SignalCoverageMatrixQuery query) {
        if (query == null || !hasText(query.agentLevel())) {
            return query;
        }
        return SignalCoverageMatrixQuery.builder()
                .projectId(query.projectId())
                .modelVersionId(query.modelVersionId())
                .periodStart(query.periodStart())
                .periodEnd(query.periodEnd())
                .environment(query.environment())
                .profile(query.profile())
                .agentLevel(null)
                .agentName(query.agentName())
                .grouping(query.grouping())
                .problemOnly(query.problemOnly())
                .selectedGapId(query.selectedGapId())
                .limit(query.limit())
                .build();
    }

    private List<RunRow> resolveRunLevels(List<RunRow> runs) {
        Map<String, String> registryLevels = registryLevelsByAgentName();
        return runs.stream()
                .map(run -> resolveRunLevel(run, registryLevels))
                .toList();
    }

    private Map<String, String> registryLevelsByAgentName() {
        return agentRegistryService.getAllAgents().stream()
                .filter(definition -> definition.name() != null && definition.level() != null)
                .collect(Collectors.toMap(
                        definition -> agentKey(definition.name()),
                        definition -> definition.level().name(),
                        (left, right) -> left,
                        LinkedHashMap::new
                ));
    }

    private RunRow resolveRunLevel(RunRow run, Map<String, String> registryLevels) {
        if (!"Unknown".equals(normalizeLevel(run.agentLevel())) || !hasText(run.agentName())) {
            return run;
        }
        String registryLevel = registryLevels.get(agentKey(run.agentName()));
        if (!hasText(registryLevel)) {
            return run;
        }
        return new RunRow(
                run.runId(),
                run.projectId(),
                run.scorecardId(),
                run.modelVersionId(),
                run.agentName(),
                registryLevel,
                run.agentGroup(),
                run.environment(),
                run.profile(),
                run.status(),
                run.durationMs(),
                run.startedAt(),
                run.costUsd(),
                run.totalTokens(),
                run.inputTokens(),
                run.outputTokens(),
                run.retryCount(),
                run.verdict(),
                run.baselineCostDeltaPercent(),
                run.inputPayload(),
                run.outputResult()
        );
    }

    private List<RunRow> filterRunsByAgentLevel(List<RunRow> runs, String agentLevel, int limit) {
        if (!hasText(agentLevel)) {
            return runs;
        }
        String normalizedFilter = normalizeLevel(agentLevel);
        return runs.stream()
                .filter(run -> normalizedFilter.equals(normalizeLevel(run.agentLevel())))
                .limit(Math.max(1, limit))
                .toList();
    }

    public Mono<SignalCoverageMatrixResponse.ReviewerInputResponse> recordReviewerInput(UUID runId, ReviewerInputRequest request) {
        return Mono.defer(() -> {
            if (runId == null) {
                return Mono.error(new IllegalArgumentException("runId обязателен"));
            }
            ReviewerInputRequest safeRequest = request == null ? ReviewerInputRequest.builder().build() : request;
            String decision = normalizeReviewerDecision(safeRequest.decision());
            OffsetDateTime reviewedAt = safeRequest.reviewedAt() == null
                    ? OffsetDateTime.now(ZoneOffset.UTC)
                    : safeRequest.reviewedAt();
            return readRepository.findRun(runId)
                    .switchIfEmpty(Mono.error(new IllegalArgumentException("Запуск не найден: " + runId)))
                    .flatMap(run -> actorResolver.resolve(firstNonBlank(safeRequest.reviewerId(), safeRequest.createdBy(), null))
                            .flatMap(actor -> persistReviewerInput(run, safeRequest, decision, reviewedAt, actor)));
        });
    }

    private Mono<SignalCoverageMatrixResponse.ReviewerInputResponse> persistReviewerInput(
            RunRow run,
            ReviewerInputRequest request,
            String decision,
            OffsetDateTime reviewedAt,
            String actor
    ) {
        String qualityStatus = firstNonBlank(request.qualityStatus(), "high");
        List<String> usedMetricCodes = request.usedMetricCodes() == null || request.usedMetricCodes().isEmpty()
                ? List.of("review_acceptance_rate", "human_override_rate")
                : request.usedMetricCodes().stream().filter(this::hasText).map(String::trim).distinct().toList();
        Map<String, Object> provenance = new LinkedHashMap<>(request.provenance() == null ? Map.of() : request.provenance());
        provenance.putIfAbsent("source", "reviewer_input_api");
        provenance.putIfAbsent("agentName", run.agentName());
        provenance.putIfAbsent("agentLevel", run.agentLevel());

        List<RunInspectorRuntimePersistenceService.SignalValueCommand> commands = new ArrayList<>();
        Map<String, Object> decisionPayload = new LinkedHashMap<>();
        decisionPayload.put("decision", decision);
        decisionPayload.put("comment", request.comment());
        decisionPayload.put("score", request.score());
        decisionPayload.put("reviewerId", actor);
        decisionPayload.put("reviewedAt", reviewedAt);
        commands.add(signalCommand(run, "reviewer_decision", decisionPayload, request.score(), "decision", qualityStatus, usedMetricCodes, provenance, reviewedAt));
        if (hasText(request.comment())) {
            commands.add(signalCommand(run, "reviewer_comment", request.comment().trim(), null, "text", qualityStatus, usedMetricCodes, provenance, reviewedAt));
        }
        if (request.score() != null) {
            commands.add(signalCommand(run, "reviewer_score", request.score(), request.score(), "score", qualityStatus, usedMetricCodes, provenance, reviewedAt));
        }

        return Flux.fromIterable(commands)
                .concatMap(runtimePersistenceService::recordSignalValue)
                .collectList()
                .flatMap(saved -> {
                    Map<String, Object> details = new LinkedHashMap<>();
                    details.put("decision", decision);
                    details.put("score", request.score());
                    details.put("reviewerId", actor);
                    details.put("recordedSignals", saved.stream().map(AgentOpsRunSignalValue::getSignalCode).toList());
                    UUID projectId = request.projectId() == null ? run.projectId() : request.projectId();
                    return auditService.record(projectId, "run", run.runId(), "reviewer_input_recorded", actor, details)
                            .then(refreshSourceHealthAfterReviewerInput())
                            .thenReturn(SignalCoverageMatrixResponse.ReviewerInputResponse.builder()
                                    .runId(run.runId())
                                    .decision(decision)
                                    .score(request.score())
                                    .reviewerId(actor)
                                    .reviewedAt(reviewedAt)
                                    .qualityStatus(qualityStatus)
                                    .recordedSignals(saved.stream().map(AgentOpsRunSignalValue::getSignalCode).toList())
                                    .recordedAt(OffsetDateTime.now(ZoneOffset.UTC))
                                    .build());
                });
    }

    private RunInspectorRuntimePersistenceService.SignalValueCommand signalCommand(
            RunRow run,
            String signalCode,
            Object value,
            BigDecimal numericValue,
            String unit,
            String qualityStatus,
            List<String> usedMetricCodes,
            Map<String, Object> provenance,
            OffsetDateTime observedAt
    ) {
        return RunInspectorRuntimePersistenceService.SignalValueCommand.builder()
                .runId(run.runId())
                .scorecardId(run.scorecardId())
                .signalCode(signalCode)
                .signalType("raw")
                .value(value)
                .numericValue(numericValue)
                .unit(unit)
                .source("reviewer_input_api")
                .qualityStatus(qualityStatus)
                .usedMetricCodes(usedMetricCodes)
                .provenance(provenance)
                .observedAt(observedAt)
                .build();
    }

    private Mono<Void> refreshSourceHealthAfterReviewerInput() {
        return sourceDataCollectionService.refreshFromRunReadModel()
                .then(sourceHealthService.recalculateSnapshots())
                .then()
                .onErrorResume(ignored -> Mono.empty());
    }

    private SignalCoverageMatrixResponse buildResponse(
            NormalizedQuery query,
            List<RunRow> runs,
            List<RuntimeSignalRow> runtimeSignals,
            List<CatalogSignalRow> catalogRows
    ) {
        OffsetDateTime now = query.periodEnd() == null ? OffsetDateTime.now(ZoneOffset.UTC) : query.periodEnd();
        Map<String, CatalogAccumulator> catalog = buildCatalog(catalogRows);
        Map<UUID, List<RuntimeSignalRow>> runtimeByRun = runtimeSignals.stream()
                .filter(signal -> signal.runId() != null)
                .collect(Collectors.groupingBy(RuntimeSignalRow::runId, LinkedHashMap::new, Collectors.toList()));
        List<RunObservation> observations = runs.stream()
                .map(run -> observeRun(run, runtimeByRun.getOrDefault(run.runId(), List.of())))
                .toList();
        List<RowAccumulator> rowAccumulators = buildRowAccumulators(query, observations);
        List<SignalCoverageMatrixResponse.RowDto> allRows = rowAccumulators.stream()
                .sorted(rowComparator())
                .map(row -> buildRow(row, catalog, now))
                .toList();
        List<SignalCoverageMatrixResponse.RowDto> visibleRows = query.problemOnly()
                ? allRows.stream().filter(SignalCoverageMatrixResponse.RowDto::problem).toList()
                : allRows;
        SignalCoverageMatrixResponse.SelectedGapDto selectedGap = selectGap(query.selectedGapId(), visibleRows, rowAccumulators, catalog, now);

        return SignalCoverageMatrixResponse.builder()
                .summary(buildSummary(query, observations, visibleRows, allRows))
                .filters(buildFilters(observations))
                .columns(buildColumns(catalog))
                .rows(visibleRows)
                .selectedGap(selectedGap)
                .build();
    }

    private SignalCoverageMatrixResponse.SummaryDto buildSummary(
            NormalizedQuery query,
            List<RunObservation> observations,
            List<SignalCoverageMatrixResponse.RowDto> visibleRows,
            List<SignalCoverageMatrixResponse.RowDto> allRows
    ) {
        List<SignalCoverageMatrixResponse.CellDto> cells = visibleRows.stream()
                .flatMap(row -> row.cells().stream())
                .toList();
        long warningCells = cells.stream().filter(cell -> "warning".equals(cell.status())).count();
        long dangerCells = cells.stream().filter(cell -> "danger".equals(cell.status())).count();
        BigDecimal average = cells.isEmpty()
                ? BigDecimal.ZERO
                : cells.stream()
                .map(SignalCoverageMatrixResponse.CellDto::coveragePercent)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .divide(BigDecimal.valueOf(cells.size()), 2, RoundingMode.HALF_UP);
        int totalAgents = (int) observations.stream()
                .map(observation -> normalizedAgentName(observation.run().agentName()))
                .filter(this::hasText)
                .distinct()
                .count();
        return SignalCoverageMatrixResponse.SummaryDto.builder()
                .periodStart(query.periodStart())
                .periodEnd(query.periodEnd())
                .updatedAt(OffsetDateTime.now(ZoneOffset.UTC))
                .environment(query.environment())
                .profile(query.profile())
                .grouping(query.grouping())
                .problemOnly(query.problemOnly())
                .totalRuns(observations.size())
                .totalAgents(totalAgents)
                .totalRows(visibleRows.size())
                .problemRows((int) allRows.stream().filter(SignalCoverageMatrixResponse.RowDto::problem).count())
                .warningCells((int) warningCells)
                .dangerCells((int) dangerCells)
                .averageCoveragePercent(average)
                .build();
    }

    private SignalCoverageMatrixResponse.FiltersDto buildFilters(List<RunObservation> observations) {
        return SignalCoverageMatrixResponse.FiltersDto.builder()
                .environments(distinctSorted(observations.stream().map(observation -> observation.run().environment()).toList()))
                .profiles(distinctSorted(observations.stream().map(observation -> observation.run().profile()).toList()))
                .agentLevels(distinctSorted(observations.stream().map(observation -> normalizeLevel(observation.run().agentLevel())).toList()))
                .agents(distinctSorted(observations.stream().map(observation -> observation.run().agentName()).toList()))
                .groupings(List.of("level_group_agent", "level", "group", "agent"))
                .statuses(List.of("good", "warning", "danger", "no_data"))
                .build();
    }

    private List<SignalCoverageMatrixResponse.ColumnDto> buildColumns(Map<String, CatalogAccumulator> catalog) {
        return CATEGORIES.stream()
                .map(category -> SignalCoverageMatrixResponse.ColumnDto.builder()
                        .key(category.key())
                        .label(category.label())
                        .description(category.description())
                        .thresholdPercent(category.threshold())
                        .signalCodes(category.signalCodes())
                        .affectedMetricCodes(metricCodesFor(category, catalog))
                        .build())
                .toList();
    }

    private SignalCoverageMatrixResponse.RowDto buildRow(RowAccumulator row, Map<String, CatalogAccumulator> catalog, OffsetDateTime now) {
        List<SignalCoverageMatrixResponse.CellDto> cells = CATEGORIES.stream()
                .map(category -> buildCell(row, category, catalog, now))
                .toList();
        boolean problem = cells.stream().anyMatch(cell -> "warning".equals(cell.status()) || "danger".equals(cell.status()));
        return SignalCoverageMatrixResponse.RowDto.builder()
                .rowId(row.rowId)
                .parentRowId(row.parentRowId)
                .rowType(row.rowType)
                .name(row.name)
                .displayName(row.displayName)
                .agentLevel(row.agentLevel)
                .groupName(row.groupName)
                .depth(row.depth)
                .childCount(row.childCount)
                .totalRuns(row.runs.size())
                .problem(problem)
                .cells(cells)
                .build();
    }

    private SignalCoverageMatrixResponse.CellDto buildCell(
            RowAccumulator row,
            CategorySpec category,
            Map<String, CatalogAccumulator> catalog,
            OffsetDateTime now
    ) {
        int totalRuns = row.runs.size();
        int runsWithSignal = 0;
        OffsetDateTime lastSeenAt = null;
        for (RunObservation observation : row.runs) {
            List<OffsetDateTime> seenAt = matchingSeenAt(observation, category);
            if (!seenAt.isEmpty()) {
                runsWithSignal++;
                OffsetDateTime latest = seenAt.stream().filter(Objects::nonNull).max(OffsetDateTime::compareTo).orElse(observation.run().startedAt());
                lastSeenAt = max(lastSeenAt, latest);
            }
        }
        BigDecimal coverage = percent(runsWithSignal, totalRuns);
        BigDecimal gap = category.threshold().subtract(coverage).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
        return SignalCoverageMatrixResponse.CellDto.builder()
                .gapId(gapId(row.rowId, category.key()))
                .rowId(row.rowId)
                .categoryKey(category.key())
                .coveragePercent(coverage)
                .status(status(totalRuns, coverage, category.threshold()))
                .lastSeenAt(lastSeenAt)
                .freshnessSeconds(freshnessSeconds(lastSeenAt, now))
                .totalRuns(totalRuns)
                .runsWithSignal(runsWithSignal)
                .thresholdPercent(category.threshold())
                .gapPercentPoints(gap)
                .signalCodes(category.signalCodes())
                .affectedMetricCodes(metricCodesFor(category, catalog))
                .affectedProfiles(profilesFor(category, catalog))
                .build();
    }

    private SignalCoverageMatrixResponse.SelectedGapDto selectGap(
            String selectedGapId,
            List<SignalCoverageMatrixResponse.RowDto> visibleRows,
            List<RowAccumulator> rowAccumulators,
            Map<String, CatalogAccumulator> catalog,
            OffsetDateTime now
    ) {
        Map<String, RowAccumulator> rowById = rowAccumulators.stream()
                .collect(Collectors.toMap(row -> row.rowId, Function.identity(), (left, right) -> left, LinkedHashMap::new));
        List<CellRef> cells = visibleRows.stream()
                .flatMap(row -> row.cells().stream().map(cell -> new CellRef(row, cell)))
                .toList();
        Optional<CellRef> requested = cells.stream()
                .filter(ref -> hasText(selectedGapId) && selectedGapId.equals(ref.cell().gapId()))
                .findFirst();
        CellRef selected = requested.orElseGet(() -> cells.stream()
                .filter(ref -> "danger".equals(ref.cell().status()) || "warning".equals(ref.cell().status()))
                .max(Comparator
                        .comparingInt((CellRef ref) -> severityRank(ref.cell().status()))
                        .thenComparing(ref -> ref.cell().gapPercentPoints(), Comparator.nullsLast(BigDecimal::compareTo)))
                .orElse(cells.isEmpty() ? null : cells.get(0)));
        if (selected == null) {
            return null;
        }
        CategorySpec category = categoryByKey(selected.cell().categoryKey());
        RowAccumulator row = rowById.get(selected.row().rowId());
        List<SignalCoverageMatrixResponse.RelatedRunDto> relatedRuns = row == null
                ? List.of()
                : row.runs.stream()
                .filter(observation -> matchingSeenAt(observation, category).isEmpty())
                .sorted(Comparator.comparing((RunObservation observation) -> observation.run().startedAt(), Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(RELATED_RUN_LIMIT)
                .map(observation -> relatedRun(observation.run()))
                .toList();
        return SignalCoverageMatrixResponse.SelectedGapDto.builder()
                .gapId(selected.cell().gapId())
                .rowId(selected.row().rowId())
                .rowType(selected.row().rowType())
                .rowName(selected.row().displayName())
                .categoryKey(category.key())
                .categoryLabel(category.label())
                .coveragePercent(selected.cell().coveragePercent())
                .thresholdPercent(selected.cell().thresholdPercent())
                .gapPercentPoints(selected.cell().gapPercentPoints())
                .status(selected.cell().status())
                .lastSeenAt(selected.cell().lastSeenAt())
                .freshnessSeconds(selected.cell().freshnessSeconds())
                .signalCodes(selected.cell().signalCodes())
                .affectedMetricCodes(selected.cell().affectedMetricCodes())
                .affectedProfiles(selected.cell().affectedProfiles())
                .relatedRuns(relatedRuns)
                .recommendations(recommendationsFor(category, selected.cell()))
                .build();
    }

    private List<SignalCoverageMatrixResponse.RecommendationDto> recommendationsFor(
            CategorySpec category,
            SignalCoverageMatrixResponse.CellDto cell
    ) {
        String priority = "danger".equals(cell.status()) ? "high" : "medium";
        SignalCoverageMatrixResponse.RecommendationDto categorySpecific = switch (category.key()) {
            case "reviewer_input" -> recommendation(
                    "connect_reviewer_input",
                    "Подключить прием оценок ревьюера",
                    "Записывать reviewer_decision с вердиктом и reviewer_comment из API ревью или webhook для каждого критичного запуска.",
                    priority,
                    "api",
                    "/api/v1/agentops/runs/{runId}/reviewer-input");
            case "retrieval_logs" -> recommendation(
                    "record_retrieval_precision",
                    "Записывать точность и трассировку поиска",
                    "Сохранять retrieval_precision_at_5 или retrieval_precision_at_k для RAG-запусков, чтобы метрики обоснованности были надежными.",
                    priority,
                    "pipeline",
                    "knowledge_retrieval");
            case "baseline_comparison" -> recommendation(
                    "record_baseline_diff_score",
                    "Записывать оценку сравнения с базовой линией",
                    "Добавить baseline_diff_score в регрессионные сценарии и повторные запуски, чтобы видеть поведенческий дрейф.",
                    priority,
                    "pipeline",
                    "scenario_runner");
            case "traceability_links" -> recommendation(
                    "record_requirement_links",
                    "Записывать связи с требованиями и доказательствами",
                    "Сохранять requirement_link_count или evidence_link_count, когда запуск связан с требованиями или критериями приемки.",
                    priority,
                    "pipeline",
                    "traceability_graph");
            case "security_events" -> recommendation(
                    "record_security_events",
                    "Записывать события политик и безопасности",
                    "Сохранять policy_violation_flag, hallucination_flag и pii_exposure_flag из safety-оценщиков.",
                    priority,
                    "pipeline",
                    "security_events");
            default -> recommendation(
                    "restore_signal_collection",
                    "Восстановить сбор сигналов",
                    "Проверить коллекторы и runtime-сохранение для отсутствующей категории и дозаполнить значения сигналов, где это возможно.",
                    priority,
                    "pipeline",
                    category.key());
        };
        List<SignalCoverageMatrixResponse.RecommendationDto> recommendations = new ArrayList<>();
        recommendations.add(categorySpecific);
        if (cell.gapPercentPoints().compareTo(BigDecimal.valueOf(25)) >= 0) {
            recommendations.add(recommendation(
                    "add_signal_sla",
                    "Добавить SLA свежести и полноты",
                    "Создать алерт, если покрытие остается ниже порога или свежесть превышает допустимую задержку.",
                    "medium",
                    "alert",
                    category.key()));
        }
        return recommendations;
    }

    private SignalCoverageMatrixResponse.RecommendationDto recommendation(
            String code,
            String title,
            String description,
            String priority,
            String actionType,
            String target
    ) {
        return SignalCoverageMatrixResponse.RecommendationDto.builder()
                .code(code)
                .title(title)
                .description(description)
                .priority(priority)
                .actionType(actionType)
                .target(target)
                .build();
    }

    private SignalCoverageMatrixResponse.RelatedRunDto relatedRun(RunRow run) {
        return SignalCoverageMatrixResponse.RelatedRunDto.builder()
                .runId(run.runId())
                .agentName(run.agentName())
                .agentLevel(normalizeLevel(run.agentLevel()))
                .status(run.status())
                .startedAt(run.startedAt())
                .inspectorPath(run.runId() == null ? null : "/agentops/run-inspector?runId=" + run.runId())
                .build();
    }

    private List<RowAccumulator> buildRowAccumulators(NormalizedQuery query, List<RunObservation> observations) {
        Map<String, RowAccumulator> rows = new LinkedHashMap<>();
        boolean includeLevels = query.grouping().contains("level");
        boolean includeGroups = query.grouping().contains("group");
        boolean includeAgents = query.grouping().contains("agent");
        for (RunObservation observation : observations) {
            RunRow run = observation.run();
            String level = normalizeLevel(run.agentLevel());
            String levelRowId = "level:" + normalizeKey(level);
            String levelGroupLabel = levelGroupLabel(level);
            String explicitGroup = trimToNull(run.agentGroup());
            boolean hasExplicitGroup = hasRealGroup(explicitGroup, level, levelGroupLabel);
            String groupDisplay = hasExplicitGroup ? explicitGroup : levelGroupLabel;
            String groupRowId = "group:" + normalizeKey(level + ":" + groupDisplay);
            boolean createGroupRow = includeGroups && (hasExplicitGroup || !includeLevels);
            if (includeLevels) {
                rows.computeIfAbsent(levelRowId, id -> RowAccumulator.level(id, level, levelGroupLabel)).add(observation);
            }
            if (createGroupRow) {
                rows.computeIfAbsent(groupRowId, id -> RowAccumulator.group(id, includeLevels ? levelRowId : null, level, groupDisplay)).add(observation);
            }
            if (includeAgents) {
                String agentName = normalizedAgentName(run.agentName());
                if (!hasText(agentName)) {
                    continue;
                }
                String agentRowId = "agent:" + normalizeKey(level + ":" + groupDisplay + ":" + agentName);
                String parentId = createGroupRow ? groupRowId : includeLevels ? levelRowId : null;
                int depth = createGroupRow ? 2 : includeLevels ? 1 : 0;
                rows.computeIfAbsent(agentRowId, id -> RowAccumulator.agent(id, parentId, level, groupDisplay, agentName, depth)).add(observation);
            }
        }
        List<RowAccumulator> result = new ArrayList<>(rows.values());
        Map<String, Long> childCounts = result.stream()
                .filter(row -> row.parentRowId != null)
                .collect(Collectors.groupingBy(row -> row.parentRowId, Collectors.counting()));
        result.forEach(row -> row.childCount = childCounts.getOrDefault(row.rowId, 0L).intValue());
        return result;
    }

    private RunObservation observeRun(RunRow run, List<RuntimeSignalRow> runtimeSignals) {
        Map<String, OffsetDateTime> signals = new LinkedHashMap<>();
        runtimeSignals.stream()
                .filter(signal -> hasText(signal.signalCode()))
                .forEach(signal -> signals.put(normalizeSignal(signal.signalCode()), firstNonNull(signal.observedAt(), run.startedAt())));
        addDerivedSignals(run, signals);
        for (CategorySpec category : CATEGORIES) {
            for (String code : category.signalCodes()) {
                if (!signals.containsKey(code) && findPayloadValue(run, code).isPresent()) {
                    signals.put(code, run.startedAt());
                }
            }
        }
        return new RunObservation(run, signals);
    }

    private void addDerivedSignals(RunRow run, Map<String, OffsetDateTime> signals) {
        OffsetDateTime timestamp = run.startedAt();
        Integer inputTokens = firstNonNull(run.inputTokens(), numericPayloadValue(run, "inputTokens", "input_tokens", "promptTokens", "prompt_tokens").map(BigDecimal::intValue).orElse(null));
        Integer outputTokens = firstNonNull(run.outputTokens(), numericPayloadValue(run, "outputTokens", "output_tokens", "completionTokens", "completion_tokens").map(BigDecimal::intValue).orElse(null));
        Integer totalTokens = firstNonNull(run.totalTokens(), numericPayloadValue(run, "totalTokens", "total_tokens").map(BigDecimal::intValue).orElse(null));
        if (inputTokens != null) {
            signals.put("prompt_tokens", timestamp);
            signals.put("input_tokens", timestamp);
        }
        if (outputTokens != null) {
            signals.put("completion_tokens", timestamp);
            signals.put("output_tokens", timestamp);
        }
        if (totalTokens != null || inputTokens != null || outputTokens != null) {
            signals.put("total_tokens", timestamp);
        }
        if (hasPayload(run)) {
            signals.put("prompt_log_count", timestamp);
        }
        if (hasInputPayload(run) && hasOutputPayload(run)) {
            signals.put("prompt_response_pair_count", timestamp);
        }
        if (run.costUsd() != null || numericPayloadValue(run, "costUsd", "cost_usd", "totalCostUsd", "total_cost_usd", "cost").isPresent()) {
            signals.put("total_cost_usd", timestamp);
            signals.put("cost_usd", timestamp);
            signals.put("cost_per_run", timestamp);
        }
        if (run.durationMs() != null || numericPayloadValue(run, "latencyMs", "latency_ms", "durationMs", "duration_ms", "responseTime", "response_time").isPresent()) {
            signals.put("latency_ms", timestamp);
            signals.put("latency_sec", timestamp);
        }
        if (run.retryCount() != null || numericPayloadValue(run, "retryCount", "retry_count").isPresent()) {
            signals.put("retry_count", timestamp);
        }
        if (collectionCount(run, "toolCalls", "tool_calls", "toolExecutions", "tool_executions").isPresent()
                || numericPayloadValue(run, "toolCallCount", "tool_call_count", "toolCallsCount", "tool_calls_count").isPresent()) {
            signals.put("tool_call_count", timestamp);
            signals.put("tool_calls_count", timestamp);
        }
        if (numericPayloadValue(run, "toolErrorCount", "tool_error_count", "toolErrors", "tool_errors").isPresent()) {
            signals.put("tool_error_count", timestamp);
        }
        if (numericPayloadValue(run, "timeoutCount", "timeout_count", "timeouts").isPresent() || normalizeText(run.status()).contains("timeout")) {
            signals.put("timeout_count", timestamp);
        }
        if (scenarioStatusPresent(run)) {
            signals.put("scenario_pass_flag", timestamp);
        }
        if (run.baselineCostDeltaPercent() != null || numericPayloadValue(run, "baselineCostDeltaPercent", "baseline_cost_delta_percent").isPresent()) {
            signals.put("baseline_cost_delta_percent", timestamp);
        }
    }

    private Map<String, CatalogAccumulator> buildCatalog(List<CatalogSignalRow> rows) {
        Map<String, CatalogAccumulator> catalog = new LinkedHashMap<>();
        for (CatalogSignalRow row : rows) {
            if (!hasText(row.signalCode())) {
                continue;
            }
            String signalCode = normalizeSignal(row.signalCode());
            CatalogAccumulator accumulator = catalog.computeIfAbsent(signalCode, key -> new CatalogAccumulator(row));
            accumulator.add(row, jsonService.toStringList(row.metricProfiles()));
        }
        return catalog;
    }

    private List<OffsetDateTime> matchingSeenAt(RunObservation observation, CategorySpec category) {
        return category.signalCodes().stream()
                .map(code -> observation.signalSeenAt().get(normalizeSignal(code)))
                .filter(Objects::nonNull)
                .toList();
    }

    private List<String> metricCodesFor(CategorySpec category, Map<String, CatalogAccumulator> catalog) {
        return category.signalCodes().stream()
                .map(code -> catalog.get(normalizeSignal(code)))
                .filter(Objects::nonNull)
                .flatMap(accumulator -> accumulator.metricCodes.stream())
                .filter(this::hasText)
                .distinct()
                .sorted(String::compareToIgnoreCase)
                .toList();
    }

    private List<String> profilesFor(CategorySpec category, Map<String, CatalogAccumulator> catalog) {
        List<String> profiles = category.signalCodes().stream()
                .map(code -> catalog.get(normalizeSignal(code)))
                .filter(Objects::nonNull)
                .flatMap(accumulator -> accumulator.profiles.stream())
                .filter(this::hasText)
                .distinct()
                .sorted(String::compareToIgnoreCase)
                .toList();
        return profiles;
    }

    private NormalizedQuery normalizeQuery(SignalCoverageMatrixQuery query) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.SECONDS);
        OffsetDateTime periodEnd = query == null || query.periodEnd() == null ? now : query.periodEnd();
        OffsetDateTime periodStart = query == null || query.periodStart() == null ? periodEnd.minusDays(DEFAULT_LOOKBACK_DAYS) : query.periodStart();
        if (periodStart.isAfter(periodEnd)) {
            throw new IllegalArgumentException("periodStart должен быть раньше periodEnd");
        }
        int limit = query == null || query.limit() == null ? DEFAULT_LIMIT : query.limit();
        String grouping = normalizeGrouping(query == null ? null : query.grouping());
        return new NormalizedQuery(
                periodStart,
                periodEnd,
                trimToNull(query == null ? null : query.environment()),
                trimToNull(query == null ? null : query.profile()),
                grouping,
                Boolean.TRUE.equals(query == null ? null : query.problemOnly()),
                trimToNull(query == null ? null : query.selectedGapId()),
                Math.min(MAX_LIMIT, Math.max(1, limit))
        );
    }

    private String normalizeGrouping(String grouping) {
        String normalized = normalizeText(grouping);
        return switch (normalized) {
            case "level", "levels" -> "level";
            case "group", "groups" -> "group";
            case "agent", "agents" -> "agent";
            default -> "level_group_agent";
        };
    }

    private String normalizeReviewerDecision(String value) {
        String decision = normalizeText(value);
        if (!VALID_REVIEWER_DECISIONS.contains(decision)) {
            throw new IllegalArgumentException("Решение ревьюера должно быть одним из: " + String.join(", ", VALID_REVIEWER_DECISIONS));
        }
        return decision;
    }

    private CategorySpec categoryByKey(String key) {
        return CATEGORIES.stream()
                .filter(category -> category.key().equals(key))
                .findFirst()
                .orElse(CATEGORIES.get(0));
    }

    private SignalCoverageMatrixResponse.CellDto findCell(SignalCoverageMatrixResponse.RowDto row, String categoryKey) {
        return row.cells().stream()
                .filter(cell -> cell.categoryKey().equals(categoryKey))
                .findFirst()
                .orElse(null);
    }

    private Comparator<RowAccumulator> rowComparator() {
        return Comparator
                .comparingInt((RowAccumulator row) -> levelRank(row.agentLevel))
                .thenComparingInt(row -> row.depth)
                .thenComparing(row -> row.displayName, String.CASE_INSENSITIVE_ORDER);
    }

    private int levelRank(String level) {
        return switch (normalizeText(level)) {
            case "l6" -> 0;
            case "l5" -> 1;
            case "l4" -> 2;
            case "l3" -> 3;
            case "l2" -> 4;
            default -> 5;
        };
    }

    private int severityRank(String status) {
        return switch (normalizeText(status)) {
            case "danger" -> 3;
            case "warning" -> 2;
            case "no_data" -> 1;
            default -> 0;
        };
    }

    private String status(int totalRuns, BigDecimal coverage, BigDecimal threshold) {
        if (totalRuns <= 0) {
            return "no_data";
        }
        if (coverage.compareTo(threshold) >= 0) {
            return "good";
        }
        if (coverage.compareTo(threshold.subtract(WARNING_BAND_POINTS)) >= 0) {
            return "warning";
        }
        return "danger";
    }

    private BigDecimal percent(long numerator, long denominator) {
        if (denominator <= 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return BigDecimal.valueOf(numerator)
                .multiply(ONE_HUNDRED)
                .divide(BigDecimal.valueOf(denominator), 2, RoundingMode.HALF_UP);
    }

    private Long freshnessSeconds(OffsetDateTime lastSeenAt, OffsetDateTime now) {
        if (lastSeenAt == null || now == null) {
            return null;
        }
        return Math.max(0L, Duration.between(lastSeenAt, now).toSeconds());
    }

    private String gapId(String rowId, String categoryKey) {
        return rowId + "::" + categoryKey;
    }

    private String normalizeLevel(String value) {
        String normalized = normalizeText(value).toUpperCase(Locale.ROOT);
        return normalized.matches("L[2-6]") ? normalized : "Unknown";
    }

    private boolean hasRealGroup(String groupName, String level, String levelLabel) {
        if (!hasText(groupName)) {
            return false;
        }
        String normalizedGroup = normalizeText(groupName);
        return !normalizedGroup.equals(normalizeText(level))
                && !normalizedGroup.equals(normalizeText(levelLabel));
    }

    private String levelGroupLabel(String level) {
        return switch (normalizeText(level)) {
            case "l6" -> "L6 Ядро сознания";
            case "l5" -> "L5 Исполнительные губернаторы";
            case "l4" -> "L4 Оркестраторы и командиры";
            case "l3" -> "L3 Специалисты";
            case "l2" -> "L2 Инструменты";
            default -> "Неизвестные агенты";
        };
    }

    private String normalizedAgentName(String value) {
        return trimToNull(value);
    }

    private String agentKey(String value) {
        return normalizeText(value);
    }

    private String normalizeSignal(String value) {
        return normalizeText(value).replace('-', '_');
    }

    private String normalizeKey(String value) {
        return normalizeText(value).replaceAll("[^a-z0-9]+", "_").replaceAll("^_|_$", "");
    }

    private String normalizeText(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private String trimToNull(String value) {
        return hasText(value) ? value.trim() : null;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (hasText(value)) {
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

    private OffsetDateTime max(OffsetDateTime left, OffsetDateTime right) {
        if (left == null) {
            return right;
        }
        if (right == null) {
            return left;
        }
        return left.isAfter(right) ? left : right;
    }

    private List<String> distinctSorted(List<String> values) {
        return values.stream()
                .filter(this::hasText)
                .map(String::trim)
                .distinct()
                .sorted(String::compareToIgnoreCase)
                .toList();
    }

    private boolean hasPayload(RunRow run) {
        return hasInputPayload(run) || hasOutputPayload(run);
    }

    private boolean hasInputPayload(RunRow run) {
        return !safeMap(run.inputPayload()).isEmpty();
    }

    private boolean hasOutputPayload(RunRow run) {
        return !safeMap(run.outputResult()).isEmpty();
    }

    private boolean scenarioStatusPresent(RunRow run) {
        if (booleanPayloadValue(run, "scenarioPassFlag", "scenario_pass_flag", "scenarioPassed", "passed").isPresent()) {
            return true;
        }
        String verdict = normalizeText(run.verdict());
        String status = normalizeText(run.status());
        return Set.of("pass", "passed", "success", "succeeded", "ok", "fail", "failed", "error", "blocked")
                .contains(verdict)
                || Set.of("success", "succeeded", "passed", "completed", "failed", "fail", "error").contains(status);
    }

    private Optional<BigDecimal> numericPayloadValue(RunRow run, String... keys) {
        return findPayloadValue(run, keys).flatMap(this::numericValue);
    }

    private Optional<Boolean> booleanPayloadValue(RunRow run, String... keys) {
        return findPayloadValue(run, keys).flatMap(this::booleanValue);
    }

    private Optional<Integer> collectionCount(RunRow run, String... keys) {
        return findPayloadValue(run, keys).flatMap(this::countValue);
    }

    private Optional<Object> findPayloadValue(RunRow run, String... keys) {
        Set<String> normalizedKeys = new LinkedHashSet<>();
        for (String key : keys) {
            if (hasText(key)) {
                normalizedKeys.add(normalizePayloadKey(key));
            }
        }
        if (normalizedKeys.isEmpty()) {
            return Optional.empty();
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.putAll(safeMap(run.inputPayload()));
        payload.putAll(safeMap(run.outputResult()));
        return findValue(payload, normalizedKeys);
    }

    private Optional<Object> findValue(Object node, Set<String> normalizedKeys) {
        if (node instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (entry.getKey() != null && normalizedKeys.contains(normalizePayloadKey(entry.getKey().toString()))) {
                    return Optional.ofNullable(entry.getValue());
                }
            }
            for (Object value : map.values()) {
                Optional<Object> nested = findValue(value, normalizedKeys);
                if (nested.isPresent()) {
                    return nested;
                }
            }
        } else if (node instanceof Collection<?> collection) {
            for (Object item : collection) {
                Optional<Object> nested = findValue(item, normalizedKeys);
                if (nested.isPresent()) {
                    return nested;
                }
            }
        }
        return Optional.empty();
    }

    private String normalizePayloadKey(String value) {
        return normalizeText(value).replaceAll("[^a-z0-9]", "");
    }

    private Optional<BigDecimal> numericValue(Object value) {
        if (value == null) {
            return Optional.empty();
        }
        if (value instanceof BigDecimal decimal) {
            return Optional.of(decimal);
        }
        if (value instanceof Number number) {
            return Optional.of(BigDecimal.valueOf(number.doubleValue()));
        }
        if (value instanceof Boolean bool) {
            return Optional.of(bool ? BigDecimal.ONE : BigDecimal.ZERO);
        }
        try {
            return Optional.of(new BigDecimal(value.toString()));
        } catch (RuntimeException ignored) {
            return Optional.empty();
        }
    }

    private Optional<Boolean> booleanValue(Object value) {
        if (value == null) {
            return Optional.empty();
        }
        if (value instanceof Boolean bool) {
            return Optional.of(bool);
        }
        if (value instanceof Number number) {
            return Optional.of(number.doubleValue() != 0D);
        }
        String normalized = normalizeText(value.toString());
        if (Set.of("true", "yes", "y", "1", "pass", "passed", "success", "accepted").contains(normalized)) {
            return Optional.of(true);
        }
        if (Set.of("false", "no", "n", "0", "fail", "failed", "rejected").contains(normalized)) {
            return Optional.of(false);
        }
        return Optional.empty();
    }

    private Optional<Integer> countValue(Object value) {
        if (value instanceof Collection<?> collection) {
            return Optional.of(collection.size());
        }
        if (value instanceof Map<?, ?> map) {
            return Optional.of(map.size());
        }
        return Optional.empty();
    }

    private Map<String, Object> safeMap(io.r2dbc.postgresql.codec.Json json) {
        try {
            return jsonService.toMap(json);
        } catch (RuntimeException ignored) {
            return Map.of();
        }
    }

    private record NormalizedQuery(
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            String environment,
            String profile,
            String grouping,
            boolean problemOnly,
            String selectedGapId,
            int limit
    ) {
    }

    private record CategorySpec(
            String key,
            String label,
            String description,
            BigDecimal threshold,
            List<String> signalCodes
    ) {
    }

    private record RunObservation(RunRow run, Map<String, OffsetDateTime> signalSeenAt) {
    }

    private record CellRef(
            SignalCoverageMatrixResponse.RowDto row,
            SignalCoverageMatrixResponse.CellDto cell
    ) {
    }

    private static final class CatalogAccumulator {
        private final String signalCode;
        private final String displayName;
        private final String category;
        private final String sourceCode;
        private final String sourceName;
        private final String qualityStatus;
        private final Long freshnessSeconds;
        private final OffsetDateTime lastSeenAt;
        private final Set<String> metricCodes = new LinkedHashSet<>();
        private final Set<String> profiles = new LinkedHashSet<>();

        private CatalogAccumulator(CatalogSignalRow row) {
            this.signalCode = row.signalCode();
            this.displayName = row.displayName();
            this.category = row.category();
            this.sourceCode = row.sourceCode();
            this.sourceName = row.sourceName();
            this.qualityStatus = row.qualityStatus();
            this.freshnessSeconds = row.freshnessSeconds();
            this.lastSeenAt = row.lastSeenAt();
        }

        private void add(CatalogSignalRow row, List<String> metricProfiles) {
            if (row.metricCode() != null && !row.metricCode().isBlank()) {
                metricCodes.add(row.metricCode());
            }
            if (metricProfiles != null) {
                metricProfiles.stream()
                        .filter(value -> value != null && !value.isBlank())
                        .forEach(profiles::add);
            }
        }
    }

    private static final class RowAccumulator {
        private final String rowId;
        private final String parentRowId;
        private final String rowType;
        private final String name;
        private final String displayName;
        private final String agentLevel;
        private final String groupName;
        private final int depth;
        private final List<RunObservation> runs = new ArrayList<>();
        private int childCount;

        private RowAccumulator(
                String rowId,
                String parentRowId,
                String rowType,
                String name,
                String displayName,
                String agentLevel,
                String groupName,
                int depth
        ) {
            this.rowId = rowId;
            this.parentRowId = parentRowId;
            this.rowType = rowType;
            this.name = name;
            this.displayName = displayName;
            this.agentLevel = agentLevel;
            this.groupName = groupName;
            this.depth = depth;
        }

        private static RowAccumulator level(String rowId, String level, String displayName) {
            return new RowAccumulator(rowId, null, "level", level, displayName, level, displayName, 0);
        }

        private static RowAccumulator group(String rowId, String parentRowId, String level, String displayName) {
            return new RowAccumulator(rowId, parentRowId, "group", displayName, displayName, level, displayName, 1);
        }

        private static RowAccumulator agent(String rowId, String parentRowId, String level, String groupName, String agentName, int depth) {
            return new RowAccumulator(rowId, parentRowId, "agent", agentName, agentName, level, groupName, depth);
        }

        private void add(RunObservation observation) {
            runs.add(observation);
        }
    }
}
