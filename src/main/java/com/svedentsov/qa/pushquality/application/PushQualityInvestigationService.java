package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushQualityInvestigationQueryPort.AffectedResultFacts;
import com.svedentsov.qa.pushquality.application.PushQualityInvestigationQueryPort.AffectedRowFacts;
import com.svedentsov.qa.pushquality.application.PushQualityInvestigationQueryPort.AffectedRowsFacts;
import com.svedentsov.qa.pushquality.application.PushQualityInvestigationQueryPort.EvaluatorFacts;
import com.svedentsov.qa.pushquality.application.PushQualityInvestigationQueryPort.InvestigationFacts;
import com.svedentsov.qa.pushquality.application.PushQualityInvestigationQueryPort.RunFacts;
import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.AffectedResult;
import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.AffectedRow;
import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.AffectedRowsResponse;
import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.AffectedRowsSort;
import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.AffectedSelection;
import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.Anomaly;
import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.BaselineMode;
import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.Capabilities;
import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.Cell;
import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.CounterMetric;
import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.Hierarchy;
import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.HierarchyRow;
import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.InvestigationRequest;
import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.InvestigationResponse;
import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.Legends;
import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.MetricValue;
import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.RunItem;
import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.Segment;
import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.Selection;
import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.Snapshot;
import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.SummaryFact;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.BAD_REQUEST;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.CONFLICT;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.GONE;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.NOT_FOUND;
import static com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.AFFECTED_POLICY_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.ANOMALY_POLICY_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.CONTRACT_VERSION;

/**
 * Builds and binds one immutable investigation snapshot. Causal labels,
 * comparability, deltas, anomaly ordering and affected-row membership are
 * server-owned; the client only renders these structured facts.
 */
@Service
public final class PushQualityInvestigationService {

    static final BigDecimal ATTENTION_SCORE_EXCLUSIVE =
        new BigDecimal("80.00");

    private static final Duration SNAPSHOT_TTL = Duration.ofMinutes(15);
    private static final int MAX_SNAPSHOTS = 256;
    private static final int MAX_RUNS = 16;
    private static final int MAX_ANOMALIES = 100;

    private static final Set<String> BATCH_RUN_TYPES = Set.of(
        "INITIAL",
        "FULL_RESCORE"
    );
    private static final Set<String> ALL_RUN_TYPES = Set.of(
        "INITIAL",
        "FULL_RESCORE",
        "ROW_CORRECTION"
    );

    private final PushProjectScopeAuthorizer authorizer;
    private final PushQualityInvestigationQueryPort queries;
    private final Clock clock;
    private final Map<String, SnapshotContext> snapshots =
        new ConcurrentHashMap<>();

    public PushQualityInvestigationService(
        PushProjectScopeAuthorizer authorizer,
        PushQualityInvestigationQueryPort queries,
        Clock clock
    ) {
        this.authorizer = Objects.requireNonNull(authorizer, "authorizer");
        this.queries = Objects.requireNonNull(queries, "queries");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<InvestigationResponse> investigate(
        UUID projectId,
        InvestigationRequest request
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(request, "request");
        Instant generatedAt = clock.instant();
        Instant from = generatedAt.minus(Duration.ofDays(
            request.windowDays()
        ));
        return authorizer.requireProjectAccess(projectId)
            .then(queries.investigate(
                projectId,
                from,
                generatedAt,
                runTypes(request),
                MAX_RUNS
            ))
            .map(facts -> response(
                projectId,
                request,
                from,
                generatedAt,
                facts
            ));
    }

    public Mono<AffectedRowsResponse> affectedRows(
        UUID projectId,
        String snapshotToken,
        String selectionId,
        int page,
        int size,
        AffectedRowsSort sort
    ) {
        if (page < 0 || size < 1 || size > 100) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST,
                "page должен быть >= 0, size — в диапазоне 1..100"
            ));
        }
        Objects.requireNonNull(sort, "sort");
        return authorizer.requireProjectAccess(projectId)
            .then(Mono.defer(() -> {
                SnapshotContext context = snapshot(
                    projectId,
                    snapshotToken
                );
                SelectionBinding binding = context.selections().get(
                    selectionId
                );
                if (binding == null) {
                    return Mono.error(new PushQualityFailure(
                        NOT_FOUND,
                        "ENTITY_NOT_IN_SNAPSHOT"
                    ));
                }
                return queries.findAffectedRows(
                        projectId,
                        binding.runId(),
                        binding.evaluatorCodes(),
                        ATTENTION_SCORE_EXCLUSIVE,
                        sort,
                        page,
                        size
                    )
                    .map(facts -> affectedResponse(
                        context,
                        binding,
                        page,
                        size,
                        facts
                    ));
            }));
    }

    private InvestigationResponse response(
        UUID projectId,
        InvestigationRequest request,
        Instant from,
        Instant generatedAt,
        InvestigationFacts facts
    ) {
        List<RunFacts> runs = facts.runs().stream()
            .sorted(Comparator.comparing(
                    PushQualityInvestigationService::occurredAt
                )
                .thenComparing(RunFacts::runId))
            .toList();
        RunFacts candidate = candidate(runs, request.candidateRunId());
        Map<UUID, RunFacts> previousBaselines = previousBaselines(runs);
        RunFacts baseline = baseline(
            runs,
            candidate,
            request,
            previousBaselines
        );
        Compatibility selectedCompatibility = compatibility(
            baseline,
            candidate
        );
        if (request.baselineMode() == BaselineMode.EXPLICIT
            && baseline != null
            && !selectedCompatibility.compatible()) {
            throw new PushQualityFailure(
                CONFLICT,
                "INCOMPATIBLE_SELECTION: "
                    + selectedCompatibility.reason()
            );
        }

        Instant expiresAt = generatedAt.plus(SNAPSHOT_TTL);
        String token = snapshotToken(
            projectId,
            request,
            facts.dataWatermark(),
            runs
        );
        Map<UUID, RunFacts> baselines = new HashMap<>(previousBaselines);
        if (candidate != null) {
            if (baseline == null) {
                baselines.remove(candidate.runId());
            } else {
                baselines.put(candidate.runId(), baseline);
            }
        }

        Map<String, Node> nodes = nodes(runs, request.hierarchy());
        Map<String, SelectionBinding> selectionBindings = new LinkedHashMap<>();
        List<HierarchyRow> hierarchy = hierarchy(
            projectId,
            token,
            runs,
            baselines,
            nodes,
            selectionBindings
        );
        List<Anomaly> anomalies = anomalies(
            projectId,
            candidate,
            baseline,
            hierarchy
        );
        hierarchy = linkAnomalies(hierarchy, anomalies);

        List<RunItem> runItems = runItems(
            projectId,
            runs,
            baselines
        );
        InvestigationResponse response = new InvestigationResponse(
            CONTRACT_VERSION,
            ANOMALY_POLICY_VERSION,
            new Snapshot(
                token,
                generatedAt,
                facts.dataWatermark(),
                expiresAt,
                true
            ),
            new Capabilities(
                false,
                false,
                true,
                false,
                false,
                true,
                true
            ),
            new Selection(
                request.windowDays(),
                from,
                generatedAt,
                request.runScope().name().toLowerCase(Locale.ROOT),
                request.baselineMode().name().toLowerCase(Locale.ROOT)
                    .replace('_', '-'),
                request.hierarchy().name().toLowerCase(Locale.ROOT),
                request.metric().name().toLowerCase(Locale.ROOT),
                candidate == null ? null : candidate.runId(),
                baseline == null ? null : baseline.runId(),
                selectedCompatibility.status(),
                selectedCompatibility.reason()
            ),
            summaryFacts(candidate, baseline, selectedCompatibility, anomalies),
            runItems,
            segments(runItems),
            hierarchy,
            anomalies,
            new Legends(
                List.of(
                    "AVAILABLE",
                    "PARTIAL",
                    "N_A",
                    "NOT_CALCULATED",
                    "FAILED"
                ),
                List.of(
                    "COMPARABLE",
                    "INCOMPATIBLE",
                    "COMPATIBLE",
                    "DIFFERENT",
                    "NO_BASELINE"
                ),
                List.of(
                    "REGRESSION",
                    "COVERAGE_LOSS",
                    "EXECUTION_INCOMPLETE",
                    "VERSION_CHANGE",
                    "FAILED_RUN",
                    "SOURCE_EXPIRED"
                )
            )
        );
        cleanupSnapshots(generatedAt);
        snapshots.put(token, new SnapshotContext(
            projectId,
            token,
            expiresAt,
            Map.copyOf(selectionBindings)
        ));
        boundSnapshots();
        return response;
    }

    private List<RunItem> runItems(
        UUID projectId,
        List<RunFacts> runs,
        Map<UUID, RunFacts> baselines
    ) {
        List<RunItem> items = new ArrayList<>(runs.size());
        for (int index = 0; index < runs.size(); index++) {
            RunFacts run = runs.get(index);
            RunFacts baseline = baselines.get(run.runId());
            Compatibility compatibility = compatibility(baseline, run);
            long expected = run.evaluators().stream()
                .mapToLong(EvaluatorFacts::expectedRows)
                .sum();
            long scored = run.evaluators().stream()
                .mapToLong(EvaluatorFacts::scoredRows)
                .sum();
            long observed = run.evaluators().stream()
                .mapToLong(EvaluatorFacts::observedRows)
                .sum();
            items.add(new RunItem(
                run.runId(),
                "r" + String.format(Locale.ROOT, "%02d", index + 1),
                occurredAt(run),
                run.completedAt(),
                run.sourceFilename(),
                run.sourceState(),
                run.runType(),
                run.status(),
                run.systemBatchVerdict(),
                run.effectiveBatchVerdict(),
                new MetricValue(
                    run.totalScore() == null
                        ? terminalFailure(run.status())
                        ? "FAILED"
                        : "NOT_CALCULATED"
                        : "AVAILABLE",
                    run.totalScore()
                ),
                counter(
                    scored,
                    expected,
                    "FORMULA_EVALUATED_OVER_ELIGIBLE"
                ),
                counter(
                    observed,
                    expected,
                    "EXECUTION_OBSERVED_OVER_EXPECTED"
                ),
                run.configFingerprint(),
                run.populationFingerprint(),
                segmentId(run),
                run.profileId(),
                run.profileVersion(),
                baseline == null ? null : baseline.runId(),
                compatibility.status(),
                compatibility.reason(),
                "/ai-agent-testing/push-quality/" + run.runId()
                    + "?projectId=" + projectId
            ));
        }
        return List.copyOf(items);
    }

    private List<HierarchyRow> hierarchy(
        UUID projectId,
        String token,
        List<RunFacts> runs,
        Map<UUID, RunFacts> baselines,
        Map<String, Node> nodes,
        Map<String, SelectionBinding> selectionBindings
    ) {
        List<HierarchyRow> result = new ArrayList<>();
        for (Node node : nodes.values()) {
            List<Cell> cells = new ArrayList<>();
            for (RunFacts run : runs) {
                List<EvaluatorFacts> values = run.evaluators().stream()
                    .filter(value -> node.evaluatorCodes().contains(
                        value.evaluatorCode()
                    ))
                    .toList();
                RunFacts baseline = baselines.get(run.runId());
                List<EvaluatorFacts> baselineValues = baseline == null
                    ? List.of()
                    : baseline.evaluators().stream()
                    .filter(value -> node.evaluatorCodes().contains(
                        value.evaluatorCode()
                    ))
                    .toList();
                String selectionId = selectionId(
                    token,
                    run.runId(),
                    node.nodeId()
                );
                List<String> boundCodes = values.isEmpty()
                    ? node.evaluatorCodes()
                    : values.stream()
                    .map(EvaluatorFacts::evaluatorCode)
                    .sorted()
                    .toList();
                selectionBindings.put(selectionId, new SelectionBinding(
                    selectionId,
                    run.runId(),
                    node.nodeId(),
                    node.nodeType(),
                    boundCodes
                ));
                cells.add(cell(
                    run,
                    baseline,
                    values,
                    baselineValues,
                    node,
                    selectionId
                ));
            }
            result.add(new HierarchyRow(
                node.nodeId(),
                node.nodeType(),
                node.parentNodeId(),
                node.code(),
                node.name(),
                node.depth(),
                node.hasChildren(),
                cells
            ));
        }
        return List.copyOf(result);
    }

    private Cell cell(
        RunFacts run,
        RunFacts baseline,
        List<EvaluatorFacts> values,
        List<EvaluatorFacts> baselineValues,
        Node node,
        String selectionId
    ) {
        Compatibility population = compatibility(baseline, run);
        BigDecimal value = aggregateScore(values);
        BigDecimal baselineValue = aggregateScore(baselineValues);
        String metricStatus = metricStatus(values, value);
        String metricComparability;
        BigDecimal delta = null;
        if (baseline == null) {
            metricComparability = "NO_BASELINE";
        } else if (!population.compatible()
            || !versionSignature(values).equals(
                versionSignature(baselineValues)
            )
            || value == null
            || baselineValue == null) {
            metricComparability = "INCOMPATIBLE";
        } else {
            metricComparability = "COMPARABLE";
            delta = value.subtract(baselineValue).setScale(
                3,
                RoundingMode.HALF_UP
            );
        }
        long scored = values.stream().mapToLong(EvaluatorFacts::scoredRows).sum();
        long expected = values.stream()
            .mapToLong(EvaluatorFacts::expectedRows)
            .sum();
        String frozenVersion = "EVALUATOR".equals(node.nodeType())
            && values.size() == 1
            ? frozenVersion(values.getFirst())
            : null;
        Long affected = "EVALUATOR".equals(node.nodeType())
            && values.size() == 1
            ? (long) values.getFirst().affectedRows()
            : null;
        return new Cell(
            run.runId(),
            metricStatus,
            value,
            delta,
            population.status(),
            metricComparability,
            scored,
            expected,
            "EVALUATOR_SCORED_OVER_EXPECTED",
            executionStatus(values),
            null,
            null,
            frozenVersion,
            affected,
            List.of(),
            selectionId
        );
    }

    private List<Anomaly> anomalies(
        UUID projectId,
        RunFacts candidate,
        RunFacts baseline,
        List<HierarchyRow> hierarchy
    ) {
        if (candidate == null) {
            return List.of();
        }
        Compatibility population = compatibility(baseline, candidate);
        List<UnrankedAnomaly> values = new ArrayList<>();
        if (terminalFailure(candidate.status())) {
            values.add(new UnrankedAnomaly(
                "FAILED_RUN",
                "danger",
                "RUN_FAILED",
                "INVESTIGATION_FAILED_RUN",
                Map.of("status", candidate.status()),
                candidate.runId(),
                baseline == null ? null : baseline.runId(),
                null,
                null,
                "state",
                null,
                null,
                null,
                population.status(),
                "INCOMPATIBLE",
                null,
                null,
                0,
                BigDecimal.ZERO
            ));
        }
        if (!"AVAILABLE".equals(candidate.sourceState())) {
            values.add(new UnrankedAnomaly(
                "SOURCE_EXPIRED",
                "informative",
                "SOURCE_UNAVAILABLE",
                "INVESTIGATION_SOURCE_EXPIRED",
                Map.of("sourceState", candidate.sourceState()),
                candidate.runId(),
                baseline == null ? null : baseline.runId(),
                null,
                null,
                "state",
                null,
                null,
                null,
                population.status(),
                baseline == null ? "NO_BASELINE" : "INCOMPATIBLE",
                null,
                null,
                5,
                BigDecimal.ZERO
            ));
        }
        long expected = candidate.evaluators().stream()
            .mapToLong(EvaluatorFacts::expectedRows)
            .sum();
        long observed = candidate.evaluators().stream()
            .mapToLong(EvaluatorFacts::observedRows)
            .sum();
        if (observed < expected) {
            values.add(new UnrankedAnomaly(
                "EXECUTION_INCOMPLETE",
                "warning",
                "EXECUTION_DENOMINATOR_LOSS",
                "INVESTIGATION_EXECUTION_INCOMPLETE",
                Map.of(
                    "observed", Long.toString(observed),
                    "expected", Long.toString(expected)
                ),
                candidate.runId(),
                baseline == null ? null : baseline.runId(),
                null,
                null,
                "execution-completeness",
                percent(observed, expected),
                null,
                expected,
                population.status(),
                baseline == null ? "NO_BASELINE" : "COMPARABLE",
                expected - observed,
                null,
                3,
                BigDecimal.valueOf(expected - observed)
            ));
        }

        Map<String, Cell> baselineCells = cellsByNode(hierarchy, baseline);
        for (HierarchyRow row : hierarchy) {
            if (!"EVALUATOR".equals(row.nodeType())) {
                continue;
            }
            Cell candidateCell = cell(row, candidate.runId());
            Cell baselineCell = baselineCells.get(row.nodeId());
            if (candidateCell == null || baselineCell == null) {
                continue;
            }
            String evaluatorCode = row.code();
            String navigation = investigationUrl(
                projectId,
                candidate.runId(),
                evaluatorCode
            );
            if (candidateCell.delta() != null
                && candidateCell.delta().signum() < 0) {
                values.add(new UnrankedAnomaly(
                    "REGRESSION",
                    candidateCell.delta().compareTo(
                        new BigDecimal("-5.00")
                    ) <= 0 ? "danger" : "warning",
                    "NEGATIVE_COMPARABLE_DELTA",
                    "INVESTIGATION_EVALUATOR_REGRESSION",
                    Map.of(
                        "evaluatorCode", evaluatorCode,
                        "delta", candidateCell.delta().toPlainString()
                    ),
                    candidate.runId(),
                    baseline.runId(),
                    row.nodeId(),
                    evaluatorCode,
                    "score",
                    candidateCell.score(),
                    candidateCell.delta(),
                    candidateCell.coverageDenominator(),
                    candidateCell.populationCompatibilityStatus(),
                    candidateCell.metricComparabilityStatus(),
                    candidateCell.affectedRowCount(),
                    candidateCell.selectionId(),
                    1,
                    candidateCell.delta().abs()
                ));
            }
            BigDecimal coverageDelta = percent(
                candidateCell.coverageNumerator(),
                candidateCell.coverageDenominator()
            ).subtract(percent(
                baselineCell.coverageNumerator(),
                baselineCell.coverageDenominator()
            ));
            if (population.compatible() && coverageDelta.signum() < 0) {
                values.add(new UnrankedAnomaly(
                    "COVERAGE_LOSS",
                    "warning",
                    "EVALUATOR_COVERAGE_LOSS",
                    "INVESTIGATION_EVALUATOR_COVERAGE_LOSS",
                    Map.of(
                        "evaluatorCode", evaluatorCode,
                        "delta", coverageDelta.toPlainString()
                    ),
                    candidate.runId(),
                    baseline.runId(),
                    row.nodeId(),
                    evaluatorCode,
                    "coverage",
                    percent(
                        candidateCell.coverageNumerator(),
                        candidateCell.coverageDenominator()
                    ),
                    coverageDelta,
                    candidateCell.coverageDenominator(),
                    candidateCell.populationCompatibilityStatus(),
                    "COMPARABLE",
                    candidateCell.affectedRowCount(),
                    candidateCell.selectionId(),
                    2,
                    coverageDelta.abs()
                ));
            }
            if (population.compatible()
                && !Objects.equals(
                    candidateCell.frozenVersion(),
                    baselineCell.frozenVersion()
                )) {
                values.add(new UnrankedAnomaly(
                    "VERSION_CHANGE",
                    "informative",
                    "FROZEN_EVALUATOR_VERSION_CHANGED",
                    "INVESTIGATION_EVALUATOR_VERSION_CHANGE",
                    Map.of(
                        "evaluatorCode", evaluatorCode,
                        "baselineVersion", String.valueOf(
                            baselineCell.frozenVersion()
                        ),
                        "candidateVersion", String.valueOf(
                            candidateCell.frozenVersion()
                        )
                    ),
                    candidate.runId(),
                    baseline.runId(),
                    row.nodeId(),
                    evaluatorCode,
                    "version",
                    null,
                    null,
                    null,
                    candidateCell.populationCompatibilityStatus(),
                    "INCOMPATIBLE",
                    candidateCell.affectedRowCount(),
                    candidateCell.selectionId(),
                    4,
                    BigDecimal.ZERO
                ));
            }
        }
        Comparator<UnrankedAnomaly> comparator = Comparator
            .comparingInt(UnrankedAnomaly::priority)
            .thenComparing(UnrankedAnomaly::magnitude, Comparator.reverseOrder())
            .thenComparing(value -> String.valueOf(value.evaluatorCode()))
            .thenComparing(UnrankedAnomaly::type);
        List<UnrankedAnomaly> ranked = values.stream()
            .sorted(comparator)
            .limit(MAX_ANOMALIES)
            .toList();
        List<Anomaly> result = new ArrayList<>(ranked.size());
        for (int index = 0; index < ranked.size(); index++) {
            UnrankedAnomaly value = ranked.get(index);
            String anomalyId = "an-" + sha256(String.join("|",
                candidate.runId().toString(),
                value.type(),
                String.valueOf(value.nodeId()),
                String.valueOf(value.delta()),
                Integer.toString(index)
            )).substring(0, 24);
            result.add(new Anomaly(
                anomalyId,
                value.type(),
                value.severity(),
                index + 1,
                value.rankReasonCode(),
                value.titleCode(),
                value.parameters(),
                value.runId(),
                value.baselineRunId(),
                value.nodeId(),
                value.evaluatorCode(),
                value.metric(),
                value.value(),
                value.delta(),
                value.denominator(),
                value.populationCompatibilityStatus(),
                value.metricComparabilityStatus(),
                value.affectedRowCount(),
                value.selectionId(),
                value.nodeId() == null
                    ? "/ai-agent-testing/push-quality/" + candidate.runId()
                        + "?projectId=" + projectId
                    : investigationUrl(
                        projectId,
                        candidate.runId(),
                        value.evaluatorCode()
                    )
            ));
        }
        return List.copyOf(result);
    }

    private static List<HierarchyRow> linkAnomalies(
        List<HierarchyRow> hierarchy,
        List<Anomaly> anomalies
    ) {
        Map<String, List<String>> byCell = anomalies.stream()
            .filter(value -> value.nodeId() != null)
            .collect(Collectors.groupingBy(
                value -> value.runId() + "\0" + value.nodeId(),
                LinkedHashMap::new,
                Collectors.mapping(Anomaly::anomalyId, Collectors.toList())
            ));
        return hierarchy.stream()
            .map(row -> new HierarchyRow(
                row.nodeId(),
                row.nodeType(),
                row.parentNodeId(),
                row.code(),
                row.name(),
                row.depth(),
                row.hasChildren(),
                row.cells().stream().map(cell -> new Cell(
                    cell.runId(),
                    cell.metricStatus(),
                    cell.score(),
                    cell.delta(),
                    cell.populationCompatibilityStatus(),
                    cell.metricComparabilityStatus(),
                    cell.coverageNumerator(),
                    cell.coverageDenominator(),
                    cell.coverageCode(),
                    cell.executionStatus(),
                    cell.systemVerdict(),
                    cell.effectiveVerdict(),
                    cell.frozenVersion(),
                    cell.affectedRowCount(),
                    byCell.getOrDefault(
                        cell.runId() + "\0" + row.nodeId(),
                        List.of()
                    ),
                    cell.selectionId()
                )).toList()
            ))
            .toList();
    }

    private static List<SummaryFact> summaryFacts(
        RunFacts candidate,
        RunFacts baseline,
        Compatibility compatibility,
        List<Anomaly> anomalies
    ) {
        if (candidate == null) {
            return List.of(new SummaryFact(
                "NO_RUNS",
                "neutral",
                null,
                null,
                null,
                Map.of()
            ));
        }
        List<SummaryFact> result = new ArrayList<>();
        if (baseline == null) {
            result.add(new SummaryFact(
                "NO_COMPARABLE_BASELINE",
                "informative",
                candidate.runId(),
                null,
                null,
                Map.of("reason", compatibility.reason())
            ));
        } else if (compatibility.compatible()
            && candidate.totalScore() != null
            && baseline.totalScore() != null) {
            result.add(new SummaryFact(
                "OVERALL_SCORE_CHANGED",
                "neutral",
                candidate.runId(),
                baseline.runId(),
                null,
                Map.of(
                    "candidate", candidate.totalScore().toPlainString(),
                    "baseline", baseline.totalScore().toPlainString(),
                    "delta", candidate.totalScore()
                        .subtract(baseline.totalScore())
                        .setScale(3, RoundingMode.HALF_UP)
                        .toPlainString()
                )
            ));
        } else {
            result.add(new SummaryFact(
                "BASELINE_INCOMPATIBLE",
                "informative",
                candidate.runId(),
                baseline.runId(),
                null,
                Map.of("reason", compatibility.reason())
            ));
        }
        anomalies.stream()
            .filter(value -> "REGRESSION".equals(value.type()))
            .findFirst()
            .ifPresent(value -> result.add(new SummaryFact(
                "LARGEST_CONFIRMED_REGRESSION",
                value.severity(),
                value.runId(),
                value.baselineRunId(),
                value.nodeId(),
                Map.of(
                    "evaluatorCode", value.evaluatorCode(),
                    "delta", value.delta().toPlainString()
                )
            )));
        if (candidate.effectiveBatchVerdict() != null) {
            result.add(new SummaryFact(
                "EFFECTIVE_VERDICT",
                "REVIEW".equals(candidate.effectiveBatchVerdict())
                    || "BLOCK".equals(candidate.effectiveBatchVerdict())
                    ? "warning"
                    : "neutral",
                candidate.runId(),
                baseline == null ? null : baseline.runId(),
                null,
                Map.of("verdict", candidate.effectiveBatchVerdict())
            ));
        }
        anomalies.stream()
            .filter(value -> "EXECUTION_INCOMPLETE".equals(value.type()))
            .findFirst()
            .ifPresent(value -> result.add(new SummaryFact(
                "EXECUTION_INCOMPLETE",
                value.severity(),
                value.runId(),
                value.baselineRunId(),
                null,
                value.parameters()
            )));
        return result.stream().limit(4).toList();
    }

    private AffectedRowsResponse affectedResponse(
        SnapshotContext context,
        SelectionBinding binding,
        int page,
        int size,
        AffectedRowsFacts facts
    ) {
        long pages = facts.totalItems() / size
            + (facts.totalItems() % size == 0 ? 0 : 1);
        return new AffectedRowsResponse(
            CONTRACT_VERSION,
            context.token(),
            new AffectedSelection(
                binding.selectionId(),
                binding.runId(),
                binding.nodeId(),
                binding.nodeType(),
                binding.evaluatorCodes(),
                AFFECTED_POLICY_VERSION
            ),
            page,
            size,
            facts.totalItems(),
            pages,
            facts.items().stream()
                .map(row -> affectedRow(binding, row))
                .toList()
        );
    }

    private static AffectedRow affectedRow(
        SelectionBinding binding,
        AffectedRowFacts row
    ) {
        List<AffectedResultFacts> ordered = row.results().stream()
            .sorted(Comparator
                .comparingInt(PushQualityInvestigationService::attentionRank)
                .thenComparing(
                    value -> value.score() == null
                        ? BigDecimal.valueOf(101)
                        : value.score()
                )
                .thenComparing(AffectedResultFacts::evaluatorCode))
            .toList();
        List<AffectedResult> results = new ArrayList<>();
        for (int index = 0; index < ordered.size(); index++) {
            AffectedResultFacts value = ordered.get(index);
            boolean exactDetail = row.rowEvaluationId() != null;
            results.add(new AffectedResult(
                value.evaluatorCode(),
                row.rowEvaluationId(),
                value.status(),
                value.score(),
                value.reasonSummary(),
                exactDetail && value.hasEvidence(),
                index + 1,
                exactDetail
                    ? "/api/v1/push-evaluations/" + binding.runId()
                        + "/rows/" + row.rowId()
                        + "/evaluations/" + row.rowEvaluationId()
                    : null
            ));
        }
        return new AffectedRow(
            row.rowId(),
            row.rowNumber(),
            row.rowEvaluationId(),
            row.systemVerdict(),
            row.effectiveVerdict(),
            row.sourceState(),
            row.contentVisibility(),
            false,
            null,
            results
        );
    }

    private SnapshotContext snapshot(UUID projectId, String token) {
        cleanupSnapshots(clock.instant());
        SnapshotContext context = snapshots.get(token);
        if (context == null || !context.expiresAt().isAfter(clock.instant())) {
            snapshots.remove(token);
            throw new PushQualityFailure(
                GONE,
                "SNAPSHOT_EXPIRED"
            );
        }
        if (!context.projectId().equals(projectId)) {
            throw new PushQualityFailure(
                NOT_FOUND,
                "ENTITY_NOT_IN_SNAPSHOT"
            );
        }
        return context;
    }

    private static Set<String> runTypes(InvestigationRequest request) {
        return switch (request.runScope()) {
            case BATCH -> BATCH_RUN_TYPES;
            case ALL -> ALL_RUN_TYPES;
            case CORRECTIONS -> Set.of("ROW_CORRECTION");
        };
    }

    private static RunFacts candidate(
        List<RunFacts> runs,
        UUID requestedId
    ) {
        if (runs.isEmpty()) {
            if (requestedId != null) {
                throw new PushQualityFailure(
                    BAD_REQUEST,
                    "INVALID_CANDIDATE"
                );
            }
            return null;
        }
        if (requestedId == null) {
            return runs.getLast();
        }
        return runs.stream()
            .filter(run -> requestedId.equals(run.runId()))
            .findFirst()
            .orElseThrow(() -> new PushQualityFailure(
                BAD_REQUEST,
                "INVALID_CANDIDATE"
            ));
    }

    private static RunFacts baseline(
        List<RunFacts> runs,
        RunFacts candidate,
        InvestigationRequest request,
        Map<UUID, RunFacts> previous
    ) {
        if (candidate == null) {
            return null;
        }
        if (request.baselineMode() == BaselineMode.PREVIOUS_COMPATIBLE) {
            return previous.get(candidate.runId());
        }
        return runs.stream()
            .filter(run -> request.baselineRunId().equals(run.runId()))
            .findFirst()
            .orElseThrow(() -> new PushQualityFailure(
                BAD_REQUEST,
                "INVALID_BASELINE"
            ));
    }

    private static Map<UUID, RunFacts> previousBaselines(List<RunFacts> runs) {
        Map<UUID, RunFacts> values = new LinkedHashMap<>();
        for (int index = 0; index < runs.size(); index++) {
            RunFacts candidate = runs.get(index);
            for (int cursor = index - 1; cursor >= 0; cursor--) {
                RunFacts possible = runs.get(cursor);
                if (compatibility(possible, candidate).compatible()) {
                    values.put(candidate.runId(), possible);
                    break;
                }
            }
        }
        return values;
    }

    private static Compatibility compatibility(
        RunFacts baseline,
        RunFacts candidate
    ) {
        if (baseline == null || candidate == null) {
            return new Compatibility("NO_BASELINE", "NO_BASELINE", false);
        }
        if (baseline.totalRows() != candidate.totalRows()) {
            return new Compatibility(
                "DIFFERENT",
                "TOTAL_POPULATION_DIFFERS",
                false
            );
        }
        if (baseline.configFingerprint() == null
            || candidate.configFingerprint() == null) {
            return new Compatibility(
                "DIFFERENT",
                "CONFIG_FINGERPRINT_MISSING",
                false
            );
        }
        if (!baseline.configFingerprint().equals(
            candidate.configFingerprint()
        )) {
            return new Compatibility(
                "DIFFERENT",
                "CONFIG_FINGERPRINT_DIFFERS",
                false
            );
        }
        return new Compatibility("COMPATIBLE", null, true);
    }

    private static Map<String, Node> nodes(
        List<RunFacts> runs,
        Hierarchy hierarchy
    ) {
        Map<String, MutableNode> values = new LinkedHashMap<>();
        for (RunFacts run : runs) {
            for (EvaluatorFacts evaluator : run.evaluators()) {
                if (hierarchy == Hierarchy.MACRO) {
                    String macro = macroGroup(evaluator.familyCode());
                    addNode(values, new MutableNode(
                        "macro:" + macro,
                        "MACRO_GROUP",
                        null,
                        macro,
                        macroLabel(macro),
                        0,
                        true
                    ), evaluator.evaluatorCode());
                    addNode(values, new MutableNode(
                        "family:" + evaluator.familyCode(),
                        "FAMILY",
                        "macro:" + macro,
                        evaluator.familyCode(),
                        evaluator.familyCode(),
                        1,
                        true
                    ), evaluator.evaluatorCode());
                    addNode(values, new MutableNode(
                        "evaluator:" + evaluator.evaluatorCode(),
                        "EVALUATOR",
                        "family:" + evaluator.familyCode(),
                        evaluator.evaluatorCode(),
                        evaluator.evaluatorName(),
                        2,
                        false
                    ), evaluator.evaluatorCode());
                } else {
                    addNode(values, new MutableNode(
                        "score-group:" + evaluator.scoreGroupId(),
                        "SCORE_GROUP",
                        null,
                        evaluator.scoreGroupId(),
                        evaluator.scoreGroupId(),
                        0,
                        true
                    ), evaluator.evaluatorCode());
                    addNode(values, new MutableNode(
                        "evaluator:" + evaluator.evaluatorCode(),
                        "EVALUATOR",
                        "score-group:" + evaluator.scoreGroupId(),
                        evaluator.evaluatorCode(),
                        evaluator.evaluatorName(),
                        1,
                        false
                    ), evaluator.evaluatorCode());
                }
            }
        }
        return values.entrySet().stream()
            .sorted(Map.Entry.comparingByKey())
            .collect(Collectors.toMap(
                Map.Entry::getKey,
                entry -> entry.getValue().freeze(),
                (left, right) -> left,
                LinkedHashMap::new
            ));
    }

    private static void addNode(
        Map<String, MutableNode> nodes,
        MutableNode candidate,
        String evaluatorCode
    ) {
        nodes.computeIfAbsent(
            candidate.nodeId(),
            ignored -> candidate
        ).evaluatorCodes().add(evaluatorCode);
    }

    private static BigDecimal aggregateScore(List<EvaluatorFacts> values) {
        BigDecimal weighted = BigDecimal.ZERO;
        long denominator = 0;
        for (EvaluatorFacts value : values) {
            if (value.averageScore() == null || value.scoredRows() == 0) {
                continue;
            }
            weighted = weighted.add(value.averageScore().multiply(
                BigDecimal.valueOf(value.scoredRows())
            ));
            denominator += value.scoredRows();
        }
        return denominator == 0
            ? null
            : weighted.divide(
                BigDecimal.valueOf(denominator),
                3,
                RoundingMode.HALF_UP
            );
    }

    private static String metricStatus(
        List<EvaluatorFacts> values,
        BigDecimal score
    ) {
        if (values.isEmpty()) {
            return "NOT_CALCULATED";
        }
        if (values.stream().anyMatch(value -> "PARTIAL".equals(
            value.status()
        ))) {
            return "PARTIAL";
        }
        if (score == null && values.stream().allMatch(value ->
            value.notApplicableRows() == value.expectedRows()
                && value.expectedRows() > 0)) {
            return "N_A";
        }
        return score == null ? "NOT_CALCULATED" : "AVAILABLE";
    }

    private static String executionStatus(List<EvaluatorFacts> values) {
        if (values.isEmpty()) {
            return "NOT_CALCULATED";
        }
        if (values.stream().anyMatch(value -> "PARTIAL".equals(
            value.status()
        ))) {
            return "PARTIAL";
        }
        if (values.stream().allMatch(value -> "COMPLETED".equals(
            value.status()
        ))) {
            return "COMPLETED";
        }
        return "NOT_CALCULATED";
    }

    private static String versionSignature(List<EvaluatorFacts> values) {
        return values.stream()
            .sorted(Comparator.comparing(EvaluatorFacts::evaluatorCode))
            .map(value -> value.evaluatorCode() + "="
                + frozenVersion(value))
            .collect(Collectors.joining("|"));
    }

    private static String frozenVersion(EvaluatorFacts value) {
        if (value.evaluatorVersionId() != null) {
            return value.evaluatorVersion() == null
                ? value.evaluatorVersionId().toString()
                : "v" + value.evaluatorVersion() + ":"
                    + value.evaluatorVersionId();
        }
        return value.evaluatorVersion() == null
            ? "LEGACY_UNKNOWN"
            : "v" + value.evaluatorVersion();
    }

    private static CounterMetric counter(
        long numerator,
        long denominator,
        String code
    ) {
        String status = denominator == 0
            ? "NOT_CALCULATED"
            : numerator == denominator ? "AVAILABLE" : "PARTIAL";
        return new CounterMetric(
            status,
            numerator,
            denominator,
            percent(numerator, denominator),
            code
        );
    }

    private static BigDecimal percent(long numerator, long denominator) {
        return denominator == 0
            ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
            : BigDecimal.valueOf(numerator)
                .multiply(BigDecimal.valueOf(100))
                .divide(
                    BigDecimal.valueOf(denominator),
                    2,
                    RoundingMode.HALF_UP
                );
    }

    private static List<Segment> segments(List<RunItem> runs) {
        Map<String, List<UUID>> grouped = new LinkedHashMap<>();
        runs.forEach(run -> grouped.computeIfAbsent(
            run.segmentId(),
            ignored -> new ArrayList<>()
        ).add(run.runId()));
        return grouped.entrySet().stream()
            .map(entry -> new Segment(
                entry.getKey(),
                entry.getValue(),
                "CONFIG_AND_POPULATION_BOUNDARY"
            ))
            .toList();
    }

    private static String segmentId(RunFacts run) {
        return "seg-" + sha256(String.join("|",
            String.valueOf(run.configFingerprint()),
            Integer.toString(run.totalRows())
        )).substring(0, 20);
    }

    private static Instant occurredAt(RunFacts run) {
        return run.completedAt() == null ? run.updatedAt() : run.completedAt();
    }

    private static boolean terminalFailure(String status) {
        return "FAILED".equals(status) || "CANCELLED".equals(status);
    }

    private static Map<String, Cell> cellsByNode(
        List<HierarchyRow> hierarchy,
        RunFacts run
    ) {
        if (run == null) {
            return Map.of();
        }
        return hierarchy.stream().collect(Collectors.toMap(
            HierarchyRow::nodeId,
            row -> cell(row, run.runId()),
            (left, right) -> left,
            LinkedHashMap::new
        ));
    }

    private static Cell cell(HierarchyRow row, UUID runId) {
        return row.cells().stream()
            .filter(value -> runId.equals(value.runId()))
            .findFirst()
            .orElse(null);
    }

    private static int attentionRank(AffectedResultFacts value) {
        return switch (value.status()) {
            case "FAILED", "UNAVAILABLE" -> 0;
            case "NOT_CALCULATED", "SKIPPED" -> 1;
            default -> 2;
        };
    }

    private static String investigationUrl(
        UUID projectId,
        UUID runId,
        String evaluatorCode
    ) {
        return "/ai-agent-testing/push-quality/investigation?projectId="
            + projectId + "&candidateRunId=" + runId
            + (evaluatorCode == null
                ? ""
                : "&evaluatorCode=" + evaluatorCode);
    }

    private static String selectionId(
        String token,
        UUID runId,
        String nodeId
    ) {
        return sha256(token + "|" + runId + "|" + nodeId);
    }

    private static String snapshotToken(
        UUID projectId,
        InvestigationRequest request,
        Instant watermark,
        List<RunFacts> runs
    ) {
        String runMaterial = runs.stream()
            .map(run -> run.runId() + ":" + run.updatedAt() + ":"
                + run.configFingerprint() + ":"
                + run.evaluators().stream()
                .map(PushQualityInvestigationService::frozenVersion)
                .collect(Collectors.joining(",")))
            .collect(Collectors.joining(";"));
        return sha256(String.join("|",
            projectId.toString(),
            request.runScope().name(),
            String.valueOf(request.candidateRunId()),
            request.baselineMode().name(),
            String.valueOf(request.baselineRunId()),
            request.hierarchy().name(),
            request.metric().name(),
            watermark.toString(),
            runMaterial
        ));
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(
                value.getBytes(StandardCharsets.UTF_8)
            );
            return java.util.HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static String macroGroup(String familyCode) {
        return switch (familyCode == null
            ? ""
            : familyCode.toUpperCase(Locale.ROOT)) {
            case "LENGTH", "COMPOSITION", "INDEPENDENCE" -> "STRUCTURE";
            case "LEXICON", "REPETITION", "STYLE", "TONE" ->
                "LANGUAGE_STYLE";
            case "PUNCTUATION", "FORMAT", "EMOJI", "GRAMMAR",
                "SPELLING" -> "PRESENTATION";
            case "ADDRESS", "CALENDAR", "COUNTRY", "CULTURE",
                "NUMBERS", "LOCALIZATION" -> "CONTEXT_DATA";
            case "CALL_TO_ACTION", "PROMO", "BRAND" ->
                "MARKETING_BRAND";
            case "HEALTH", "ALCOHOL", "ETHICS", "SAFETY" ->
                "SAFETY_ETHICS";
            default -> "OTHER";
        };
    }

    private static String macroLabel(String code) {
        return switch (code) {
            case "STRUCTURE" -> "Оформление";
            case "LANGUAGE_STYLE" -> "Язык и стиль";
            case "PRESENTATION" -> "Представление";
            case "CONTEXT_DATA" -> "Контекст и данные";
            case "MARKETING_BRAND" -> "Маркетинг и бренд";
            case "SAFETY_ETHICS" -> "Этика и риски";
            default -> "Другое";
        };
    }

    private void cleanupSnapshots(Instant now) {
        snapshots.entrySet().removeIf(entry ->
            !entry.getValue().expiresAt().isAfter(now)
        );
    }

    private void boundSnapshots() {
        if (snapshots.size() <= MAX_SNAPSHOTS) {
            return;
        }
        snapshots.entrySet().stream()
            .sorted(Map.Entry.comparingByValue(
                Comparator.comparing(SnapshotContext::expiresAt)
            ))
            .limit(snapshots.size() - MAX_SNAPSHOTS)
            .map(Map.Entry::getKey)
            .toList()
            .forEach(snapshots::remove);
    }

    private record Compatibility(
        String status,
        String reason,
        boolean compatible
    ) {
    }

    private record Node(
        String nodeId,
        String nodeType,
        String parentNodeId,
        String code,
        String name,
        int depth,
        boolean hasChildren,
        List<String> evaluatorCodes
    ) {
    }

    private record MutableNode(
        String nodeId,
        String nodeType,
        String parentNodeId,
        String code,
        String name,
        int depth,
        boolean hasChildren,
        Set<String> evaluatorCodes
    ) {

        private MutableNode(
            String nodeId,
            String nodeType,
            String parentNodeId,
            String code,
            String name,
            int depth,
            boolean hasChildren
        ) {
            this(
                nodeId,
                nodeType,
                parentNodeId,
                code,
                name,
                depth,
                hasChildren,
                new LinkedHashSet<>()
            );
        }

        private Node freeze() {
            return new Node(
                nodeId,
                nodeType,
                parentNodeId,
                code,
                name,
                depth,
                hasChildren,
                evaluatorCodes.stream().sorted().toList()
            );
        }
    }

    private record SelectionBinding(
        String selectionId,
        UUID runId,
        String nodeId,
        String nodeType,
        List<String> evaluatorCodes
    ) {

        private SelectionBinding {
            evaluatorCodes = List.copyOf(evaluatorCodes);
        }
    }

    private record SnapshotContext(
        UUID projectId,
        String token,
        Instant expiresAt,
        Map<String, SelectionBinding> selections
    ) {
    }

    private record UnrankedAnomaly(
        String type,
        String severity,
        String rankReasonCode,
        String titleCode,
        Map<String, String> parameters,
        UUID runId,
        UUID baselineRunId,
        String nodeId,
        String evaluatorCode,
        String metric,
        BigDecimal value,
        BigDecimal delta,
        Long denominator,
        String populationCompatibilityStatus,
        String metricComparabilityStatus,
        Long affectedRowCount,
        String selectionId,
        int priority,
        BigDecimal magnitude
    ) {
    }
}
