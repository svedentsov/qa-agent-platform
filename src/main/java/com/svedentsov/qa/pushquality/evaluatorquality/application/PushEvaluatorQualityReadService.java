package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushEvaluatorExecutionHistoryPort;
import com.svedentsov.qa.pushquality.application.PushEvaluatorExecutionHistoryPort.ExecutionQuery;
import com.svedentsov.qa.pushquality.application.PushEvaluatorExecutionHistoryPort.FleetExecutionQuery;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.ExecutionSummary;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.OutcomeState;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityCalculationPort.ObservationInput;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityComparisonPort.ManualRunIdentity;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityComparisonPort.ManualRunKind;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityReadModels.Capabilities;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityReadModels.*;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityReadPort.*;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualitySnapshotTokenPort.CursorToken;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualitySnapshotTokenPort.SnapshotToken;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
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

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATION_READ;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_ORACLE_READ;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.BAD_REQUEST;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.CONFLICT;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.NOT_FOUND;

/** Server-side assembly of the evaluator quality product read model. */
@Service
public final class PushEvaluatorQualityReadService {

    public static final String READ_MODEL_VERSION =
        "push-evaluator-quality-read-model-v2";
    private static final Duration SNAPSHOT_TTL = Duration.ofMinutes(15);
    private static final int DEFAULT_ROW_LIMIT = 30;
    private static final int MAX_ROW_LIMIT = 100;
    private static final int DEFAULT_COLUMN_LIMIT = 8;
    private static final int MAX_FLEET_RESULTS = 20_000;
    private static final int DETAIL_RUN_LIMIT = 100;
    private static final DateTimeFormatter COLUMN_LABEL = DateTimeFormatter
        .ofPattern("dd MMM", new Locale("ru", "RU"))
        .withZone(ZoneOffset.UTC);

    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushEvaluatorExecutionHistoryPort history;
    private final PushEvaluatorQualityReadPort reads;
    private final PushEvaluatorQualitySnapshotTokenPort tokens;
    private final PushEvaluatorQualityCanonicalizer canonicalizer;
    private final PushEvaluatorQualityStatistics statistics;
    private final ObjectMapper mapper;
    private final Clock clock;

    @Autowired
    public PushEvaluatorQualityReadService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushEvaluatorExecutionHistoryPort history,
        PushEvaluatorQualityReadPort reads,
        PushEvaluatorQualitySnapshotTokenPort tokens,
        ObjectMapper mapper
    ) {
        this(
            projects, permissions, history, reads, tokens, mapper,
            Clock.systemUTC()
        );
    }

    PushEvaluatorQualityReadService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushEvaluatorExecutionHistoryPort history,
        PushEvaluatorQualityReadPort reads,
        PushEvaluatorQualitySnapshotTokenPort tokens,
        ObjectMapper mapper,
        Clock clock
    ) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.history = Objects.requireNonNull(history, "history");
        this.reads = Objects.requireNonNull(reads, "reads");
        this.tokens = Objects.requireNonNull(tokens, "tokens");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.canonicalizer = new PushEvaluatorQualityCanonicalizer(mapper);
        this.statistics = new PushEvaluatorQualityStatistics();
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public record MatrixQuery(
        UUID projectId,
        Integer windowDays,
        String runScope,
        String metric,
        String search,
        Boolean changesOnly,
        String cursor,
        Integer limit,
        String snapshotToken
    ) {
    }

    public Mono<Matrix> matrix(MatrixQuery query, Capabilities capabilities) {
        return Mono.defer(() -> {
            MatrixFilter filter = matrixFilter(query);
            SnapshotToken supplied = decodeSnapshot(query.snapshotToken());
            Instant asOf = supplied == null
                ? clock.instant().truncatedTo(java.time.temporal.ChronoUnit.MILLIS)
                : supplied.asOf();
            String filterHash = canonicalizer.sha256(filter.canonical());
            validateSnapshot(supplied, query.projectId(), filterHash);
            return authorize(query.projectId())
                .then(Mono.defer(() -> Mono.zip(
                    history.listFleet(new FleetExecutionQuery(
                        query.projectId(), asOf.minus(Duration.ofDays(
                            filter.windowDays()
                        )), asOf, filter.runScope(),
                        DEFAULT_COLUMN_LIMIT, MAX_FLEET_RESULTS
                    )).collectList(),
                    reads.listCatalog().collectList(),
                    reads.listLatestMarkers(query.projectId(), asOf).collectList()
                )))
                .map(parts -> assembleMatrix(
                    query, filter, supplied, filterHash, asOf,
                    parts.getT1(), parts.getT2(), parts.getT3(), capabilities
                ));
        });
    }

    public Mono<Detail> evaluatorDetail(
        UUID projectId,
        String evaluatorCode,
        Integer windowDays,
        String runScope,
        String metric,
        Capabilities capabilities
    ) {
        String evaluator = evaluator(evaluatorCode);
        int window = days(windowDays);
        String scope = runScope(runScope);
        validateMetric(metric, false);
        Instant asOf = clock.instant().truncatedTo(
            java.time.temporal.ChronoUnit.MILLIS
        );
        return authorize(projectId)
            .then(Mono.defer(() -> {
                Mono<Optional<BaselineHead>> baseline = reads.findBaselineHead(
                        projectId, evaluator
                    ).map(Optional::of).defaultIfEmpty(Optional.empty());
                return Mono.zip(
                reads.findCatalog(evaluator)
                    .switchIfEmpty(notFound()),
                baseline,
                reads.listVersions(evaluator, 50).collectList(),
                reads.listPolicies(projectId, evaluator).collectList(),
                history.list(new ExecutionQuery(
                    projectId, evaluator, null, null, scope, null, null,
                    asOf.minus(Duration.ofDays(window)), asOf,
                    null, null, DETAIL_RUN_LIMIT
                )).collectList(),
                reads.listComparisons(projectId, evaluator, 0, 50)
                    .collectList(),
                reads.listEvidenceForEvaluator(projectId, evaluator)
                    .collectList()
                );
            }))
            .map(parts -> detail(
                asOf, parts.getT1(), parts.getT2(), parts.getT3(),
                parts.getT4(), parts.getT5(), parts.getT6(), parts.getT7(),
                capabilities
            ));
    }

    public Mono<ComparisonPage> comparisonPage(
        UUID projectId,
        String evaluatorCode,
        String cursor,
        Integer requestedLimit,
        Capabilities capabilities
    ) {
        String evaluator = evaluator(evaluatorCode);
        int limit = limit(requestedLimit);
        String digest = canonicalizer.sha256(Map.of(
            "kind", "comparison-page", "projectId", projectId,
            "evaluatorCode", evaluator
        ));
        int offset = offset(cursor, digest);
        return authorize(projectId)
            .then(Mono.defer(() -> reads.findCatalog(evaluator)
                .switchIfEmpty(notFound())
                .then(Mono.zip(
                    reads.listComparisons(
                        projectId, evaluator, offset, limit + 1
                    ).collectList(),
                    reads.countComparisons(projectId, evaluator)
                ))))
            .map(parts -> {
                List<ComparisonView> loaded = parts.getT1();
                boolean more = loaded.size() > limit;
                List<ComparisonSummary> items = loaded.stream()
                    .limit(limit).map(this::summary).toList();
                long version = loaded.stream()
                    .mapToLong(ComparisonView::aggregateRevision)
                    .max().orElse(1L);
                String next = more ? tokens.encodeCursor(new CursorToken(
                    PushEvaluatorQualitySnapshotTokenPort.VERSION,
                    digest, offset + limit
                )) : null;
                return new ComparisonPage(
                    items, next, more, version, parts.getT2(), capabilities
                );
            });
    }

    public Mono<Comparison> comparison(
        UUID projectId,
        String evaluatorCode,
        UUID comparisonId,
        Capabilities capabilities
    ) {
        String evaluator = evaluator(evaluatorCode);
        if (comparisonId == null) return Mono.error(new PushQualityFailure(
            BAD_REQUEST, "COMPARISON_ID_REQUIRED"
        ));
        Instant asOf = clock.instant().truncatedTo(
            java.time.temporal.ChronoUnit.MILLIS
        );
        return authorize(projectId)
            .then(Mono.defer(() -> Mono.zip(
                reads.findComparison(projectId, evaluator, comparisonId)
                    .switchIfEmpty(notFound()),
                reads.listEvidence(projectId, evaluator, comparisonId)
                    .collectList(),
                reads.comparisonOutcome(projectId, evaluator, comparisonId)
            )))
            .map(parts -> comparison(
                asOf, parts.getT1(), parts.getT2(), parts.getT3(), capabilities
            ));
    }

    public Mono<EvidenceItemPage> comparisonItems(
        UUID projectId,
        String evaluatorCode,
        UUID comparisonId,
        String filter,
        String cursor,
        Integer requestedLimit,
        Capabilities capabilities
    ) {
        String evaluator = evaluator(evaluatorCode);
        if (comparisonId == null) return Mono.error(new PushQualityFailure(
            BAD_REQUEST, "COMPARISON_ID_REQUIRED"
        ));
        int limit = limit(requestedLimit);
        String normalizedFilter = filter == null ? ""
            : filter.trim().toUpperCase(Locale.ROOT);
        String digest = canonicalizer.sha256(Map.of(
            "kind", "comparison-items", "projectId", projectId,
            "evaluatorCode", evaluator, "comparisonId", comparisonId,
            "filter", normalizedFilter,
            "oracleShape", capabilities.canViewOracleRows()
        ));
        int offset = offset(cursor, digest);
        Mono<Void> itemAccess = authorize(projectId).then(
            normalizedFilter.isEmpty()
                ? Mono.empty()
                : permissions.require(PUSH_QUALITY_ORACLE_READ)
        );
        return itemAccess
            .then(Mono.defer(() -> reads.findComparison(
                    projectId, evaluator, comparisonId
                )
                .switchIfEmpty(notFound())))
            .then(Mono.defer(() -> Mono.zip(
                reads.listItems(
                    projectId, evaluator, comparisonId, normalizedFilter,
                    offset, limit + 1
                ).collectList(),
                reads.countItems(
                    projectId, evaluator, comparisonId, normalizedFilter
                )
            )))
            .onErrorMap(IllegalArgumentException.class, error ->
                new PushQualityFailure(
                    BAD_REQUEST, "INVALID_COMPARISON_ITEM_FILTER", error
                ))
            .map(parts -> {
                List<ItemView> loaded = parts.getT1();
                boolean more = loaded.size() > limit;
                List<EvidenceItem> items = loaded.stream().limit(limit)
                    .map(item -> evidenceItem(
                        evaluator, item, capabilities.canViewOracleRows()
                    )).toList();
                String next = more ? tokens.encodeCursor(new CursorToken(
                    PushEvaluatorQualitySnapshotTokenPort.VERSION,
                    digest, offset + limit
                )) : null;
                return new EvidenceItemPage(
                    items, next, more, parts.getT2(), capabilities
                );
            });
    }

    private Matrix assembleMatrix(
        MatrixQuery query,
        MatrixFilter filter,
        SnapshotToken supplied,
        String filterHash,
        Instant asOf,
        List<ExecutionSummary> executions,
        List<CatalogEntry> catalog,
        List<LatestMarker> markers,
        Capabilities capabilities
    ) {
        Map<UUID, ExecutionSummary> representativeRuns = executions.stream()
            .collect(Collectors.toMap(
                ExecutionSummary::runId, Function.identity(),
                (left, ignored) -> left, LinkedHashMap::new
            ));
        List<MatrixColumn> columns = representativeRuns.values().stream()
            .sorted(Comparator.comparing(ExecutionSummary::startedAt)
                .thenComparing(ExecutionSummary::runId))
            .map(run -> new MatrixColumn(
                run.runId(), COLUMN_LABEL.format(run.startedAt()),
                run.startedAt(), run.runStatus()
            )).toList();
        Map<String, CatalogEntry> catalogByCode = catalog.stream()
            .collect(Collectors.toMap(
                CatalogEntry::evaluatorCode, Function.identity(),
                (left, ignored) -> left, LinkedHashMap::new
            ));
        executions.forEach(execution -> catalogByCode.putIfAbsent(
            execution.evaluatorCode(),
            new CatalogEntry(
                execution.evaluatorCode(), execution.evaluatorCode(),
                execution.familyCode(), new VersionView(
                    execution.evaluatorVersionId(), execution.evaluatorVersion(),
                    "0".repeat(64), "v" + execution.evaluatorVersion()
                )
            )
        ));
        Map<String, LatestMarker> markerByCode = markers.stream()
            .collect(Collectors.toMap(
                LatestMarker::evaluatorCode, Function.identity(),
                (left, ignored) -> left
            ));
        Map<String, Map<UUID, ExecutionSummary>> byEvaluator = executions
            .stream().collect(Collectors.groupingBy(
                ExecutionSummary::evaluatorCode,
                Collectors.toMap(
                    ExecutionSummary::runId, Function.identity(),
                    (left, ignored) -> left
                )
            ));

        List<MutableMatrixRow> mutable = new ArrayList<>();
        for (CatalogEntry entry : catalogByCode.values()) {
            if (!matchesSearch(entry, filter.search())) continue;
            List<MatrixCell> cells = cells(
                entry, columns,
                byEvaluator.getOrDefault(entry.evaluatorCode(), Map.of()),
                filter.metric()
            );
            LatestMarker marker = markerByCode.get(entry.evaluatorCode());
            boolean changed = cells.stream().anyMatch(cell ->
                cell.blocker() || cell.delta() != null
                    && Math.abs(cell.delta()) >= 0.005
            ) || marker != null && marker.recommendation() != null
                && Set.of(
                    "REGRESSION_LIKELY", "TECHNICAL_BLOCKED",
                    "QUALITY_BELOW_FLOOR", "LABEL_QUALITY_BLOCKED"
                ).contains(marker.recommendation());
            if (filter.changesOnly() && !changed) continue;
            double severity = cells.stream().mapToDouble(cell -> {
                if (cell.blocker()) return 10;
                return cell.delta() == null ? 0 : Math.abs(cell.delta());
            }).max().orElse(0);
            mutable.add(new MutableMatrixRow(entry, cells, marker, severity));
        }
        mutable.sort(Comparator
            .comparingDouble(MutableMatrixRow::severity).reversed()
            .thenComparing(value -> value.entry().evaluatorName(),
                String.CASE_INSENSITIVE_ORDER)
            .thenComparing(value -> value.entry().evaluatorCode()));
        Map<String, Double> rawPValues = mutable.stream()
            .filter(value -> value.marker() != null
                && value.marker().fleetRawPValue() != null)
            .collect(Collectors.toMap(
                value -> value.entry().evaluatorCode(),
                value -> value.marker().fleetRawPValue(),
                (left, ignored) -> left,
                LinkedHashMap::new
            ));
        Map<String, Double> adjustedPValues = statistics.benjaminiHochberg(
            rawPValues
        );
        List<MutableMatrixRow> fleetOrder = mutable.stream()
            .sorted(Comparator
                .comparing(
                    (MutableMatrixRow value) -> adjustedPValues.get(
                        value.entry().evaluatorCode()
                    ),
                    Comparator.nullsLast(Double::compareTo)
                )
                .thenComparing(
                    Comparator.comparingDouble(MutableMatrixRow::severity)
                        .reversed()
                )
                .thenComparing(value -> value.entry().evaluatorCode()))
            .toList();
        Map<String, Integer> fleetRanks = new LinkedHashMap<>();
        for (int index = 0; index < fleetOrder.size(); index++) {
            fleetRanks.put(
                fleetOrder.get(index).entry().evaluatorCode(), index + 1
            );
        }
        List<MatrixRow> allRows = new ArrayList<>();
        for (int index = 0; index < mutable.size(); index++) {
            MutableMatrixRow value = mutable.get(index);
            LatestMarker marker = value.marker();
            allRows.add(new MatrixRow(
                value.entry().evaluatorCode(), value.entry().evaluatorName(),
                value.entry().familyCode(), value.cells(),
                marker == null ? null : marker.comparisonId(),
                marker == null ? null : marker.recommendation(),
                marker == null ? null : humanVerdict(marker.humanVerdict()),
                index + 1,
                fleetRanks.get(value.entry().evaluatorCode()),
                adjustedPValues.get(value.entry().evaluatorCode())
            ));
        }
        String cohortHash = canonicalizer.sha256(Map.of(
            "readModelVersion", READ_MODEL_VERSION,
            "filterHash", filterHash,
            "columns", columns.stream().map(MatrixColumn::operationalRunId)
                .toList(),
            "evaluators", allRows.stream().map(MatrixRow::evaluatorCode).toList(),
            "markers", allRows.stream().map(row -> Objects.toString(
                row.latestComparisonId(), "NONE"
            )).toList()
        ));
        long readModelVersion = Math.max(1, asOf.toEpochMilli());
        Instant expiresAt;
        String rawToken;
        if (supplied == null) {
            expiresAt = asOf.plus(SNAPSHOT_TTL);
            rawToken = tokens.encode(new SnapshotToken(
                PushEvaluatorQualitySnapshotTokenPort.VERSION,
                query.projectId(), asOf, expiresAt, filterHash, cohortHash,
                DEFAULT_COLUMN_LIMIT, readModelVersion
            ));
        } else {
            if (!supplied.cohortHash().equals(cohortHash)) {
                throw new PushQualityFailure(
                    CONFLICT, "EVALUATOR_QUALITY_SNAPSHOT_COHORT_CHANGED"
                );
            }
            expiresAt = supplied.expiresAt();
            rawToken = query.snapshotToken();
            readModelVersion = supplied.readModelVersion();
        }
        String tokenDigest = tokens.digest(rawToken);
        int offset = offset(query.cursor(), tokenDigest);
        int limit = limit(query.limit());
        int end = Math.min(allRows.size(), offset + limit);
        List<MatrixRow> page = offset >= allRows.size()
            ? List.of() : List.copyOf(allRows.subList(offset, end));
        boolean more = end < allRows.size();
        String next = more ? tokens.encodeCursor(new CursorToken(
            PushEvaluatorQualitySnapshotTokenPort.VERSION,
            tokenDigest, end
        )) : null;
        String etag = "\"" + canonicalizer.sha256(Map.of(
            "tokenDigest", tokenDigest,
            "cohortHash", cohortHash,
            "offset", offset,
            "limit", limit
        )) + "\"";
        return new Matrix(
            rawToken, expiresAt, etag, asOf, readModelVersion, cohortHash,
            columns, page, next, more, allRows.size(), capabilities
        );
    }

    private Detail detail(
        Instant asOf,
        CatalogEntry catalog,
        Optional<BaselineHead> baseline,
        List<VersionView> versions,
        List<PolicyView> policies,
        List<ExecutionSummary> executions,
        List<ComparisonView> comparisons,
        List<EvidenceView> evidence,
        Capabilities capabilities
    ) {
        BaselineHead head = baseline.orElse(null);
        List<BaselineOption> options = new ArrayList<>();
        if (head != null && head.approvedVersion() != null) {
            options.add(new BaselineOption(
                "PREVIOUS_APPROVED", head.approvedVersion().versionId().toString(),
                version(head.approvedVersion()), "Предыдущая одобренная",
                true, true, false, null
            ));
        }
        if (head != null && head.goldenVersion() != null) {
            options.add(new BaselineOption(
                "GOLDEN_VERSION", head.goldenVersion().versionId().toString(),
                version(head.goldenVersion()), "Закреплённая golden-версия",
                true, true, false, null
            ));
        }
        versions.stream()
            .sorted(Comparator.comparingInt(VersionView::version).reversed())
            .forEach(saved -> options.add(new BaselineOption(
                "SAVED_VERSION", saved.versionId().toString(), version(saved),
                "Сохранённая v" + saved.version(), true, false, true,
                "SAVED_VERSION_REPLAY_REQUIRED_ON_SHARED_REVISIONS"
            )));
        Map<UUID, VersionView> versionsById = versions.stream()
            .collect(Collectors.toMap(
                VersionView::versionId, Function.identity(),
                (left, ignored) -> left
            ));
        Set<UUID> seenRuns = new LinkedHashSet<>();
        executions.stream()
            .filter(run -> versionsById.containsKey(run.evaluatorVersionId()))
            .filter(run -> seenRuns.add(run.runId()))
            .limit(20).forEach(run -> options.add(new BaselineOption(
                "MANUAL_RUN", new ManualRunIdentity(
                    ManualRunKind.OPERATIONAL_RUN, run.runId()
                ).selector(),
                version(versionsById.get(run.evaluatorVersionId())),
                "Прогон " + COLUMN_LABEL.format(run.startedAt()),
                true, false, true,
                "MANUAL_RUN_REPLAY_REQUIRED_ON_SHARED_REVISIONS"
            )));
        options.add(new BaselineOption(
            "NONE", "NONE", null, "Создать первый baseline",
            true, true, false, null
        ));

        Map<UUID, List<EvidenceView>> evidenceByComparison = evidence.stream()
            .collect(Collectors.groupingBy(EvidenceView::comparisonId));
        List<Object> timeline = new ArrayList<>();
        List<ExecutionSummary> chronological = executions.stream()
            .sorted(Comparator.comparing(ExecutionSummary::startedAt))
            .toList();
        for (ExecutionSummary run : chronological) {
            boolean comparable = run.resultSchemaVersion() != null
                && !run.resultSchemaVersion().isBlank();
            timeline.add(new OperationalPoint(
                "OPERATIONAL", run.startedAt(), run.runId(),
                operationalScore(run), coverage(run), technicalState(run),
                comparable,
                operationalSegmentId(run),
                comparable ? null : "RESULT_SCHEMA_VERSION_UNAVAILABLE",
                run.evaluatorVersionId()
            ));
        }
        comparisons.stream()
            .filter(value -> value.status() == ComparisonStatus.READY)
            .sorted(Comparator.comparing(ComparisonView::createdAt))
            .forEach(value -> {
                SnapshotData snapshot = snapshot(value.recommendationSnapshot());
                ObservationInput golden = snapshot.observations().stream()
                    .filter(observation -> observation.source()
                        == EvidenceSource.GOLDEN)
                    .filter(observation -> observation.side()
                        == ComparisonSide.CANDIDATE)
                    .findFirst().orElse(null);
                timeline.add(new TruthPoint(
                    "TRUTH_BASED_QUALITY", value.readyAt() == null
                        ? value.updatedAt() : value.readyAt(),
                    value.comparisonId(), value.recommendation(),
                    golden == null ? List.of() : metrics(golden),
                    evidenceByComparison.getOrDefault(
                        value.comparisonId(), List.of()
                    ).stream().map(this::evidence).toList(),
                    snapshot.comparable(),
                    truthSegmentId(
                        value,
                        snapshot,
                        evidenceByComparison.getOrDefault(
                            value.comparisonId(), List.of()
                        )
                    ),
                    decision(value.latestDecision())
                ));
            });
        timeline.sort(Comparator.comparing(point -> point instanceof OperationalPoint op
            ? op.occurredAt() : ((TruthPoint) point).occurredAt()));
        long readModelVersion = Math.max(
            1, comparisons.stream().mapToLong(ComparisonView::aggregateRevision)
                .max().orElse(asOf.toEpochMilli())
        );
        return new Detail(
            readModelVersion, asOf, catalog.evaluatorCode(),
            catalog.evaluatorName(), catalog.familyCode(),
            version(catalog.currentVersion()),
            head == null ? null : version(head.approvedVersion()),
            head == null ? null : version(head.goldenVersion()),
            timeline,
            comparisons.stream().map(this::summary).toList(),
            options, versions.stream().map(this::version).toList(),
            policies.stream().map(this::policy).toList(), capabilities
        );
    }

    private Comparison comparison(
        Instant asOf,
        ComparisonView value,
        List<EvidenceView> evidence,
        ComparisonOutcomeView outcome,
        Capabilities capabilities
    ) {
        SnapshotData snapshot = snapshot(value.recommendationSnapshot());
        Map<EvidenceSource, EvidenceView> revisions = evidence.stream()
            .collect(Collectors.toMap(
                EvidenceView::source, Function.identity(),
                (left, ignored) -> left, () -> new EnumMap<>(EvidenceSource.class)
            ));
        List<ComparisonSlice> slices = new ArrayList<>();
        for (EvidenceSource source : EvidenceSource.values()) {
            EvidenceView revision = revisions.get(source);
            if (revision == null) continue;
            ObservationInput candidate = observation(
                snapshot, source, ComparisonSide.CANDIDATE
            );
            ObservationInput baseline = observation(
                snapshot, source, ComparisonSide.BASELINE
            );
            List<SourceEffect> effects = snapshot.effects().stream()
                .filter(effect -> effect.source() == source).toList();
            boolean ready = value.status() == ComparisonStatus.READY;
            slices.add(new ComparisonSlice(
                source.name(), evidence(revision),
                candidate == null ? List.of() : metrics(candidate),
                baseline == null ? List.of() : metrics(baseline),
                ready ? effects.stream().map(this::delta).toList() : List.of(),
                candidate == null ? List.of()
                    : technicalGates(source, candidate, snapshot.findings()),
                ready && snapshot.comparable(),
                ready && snapshot.comparable() ? null
                    : comparabilityReason(value)
            ));
        }
        List<String> reasons = new ArrayList<>(value.recommendationReasons());
        if (value.failureCode() != null && !reasons.contains(value.failureCode())) {
            reasons.add(value.failureCode());
        }
        if (value.recommendation() == null && reasons.isEmpty()) {
            reasons.add("COMPARISON_" + value.status().name());
        }
        return new Comparison(
            value.aggregateRevision(), asOf, value.evaluatorCode(),
            value.evaluatorName(), summary(value), outcomes(asOf, value, outcome),
            slices,
            comparisonCapabilities(value, capabilities),
            reasons, costStatus(snapshot), value.policyVersionId(),
            value.policyVersion(), value.metricSnapshotHash()
        );
    }

    private static ComparisonOutcomeSummary outcomes(
        Instant asOf,
        ComparisonView comparison,
        ComparisonOutcomeView value
    ) {
        Instant end = comparison.readyAt() != null
            ? comparison.readyAt()
            : switch (comparison.status()) {
                case FAILED, CANCELLED, STALE -> comparison.updatedAt();
                default -> asOf;
            };
        long durationMs = Math.max(
            0, Duration.between(comparison.createdAt(), end).toMillis()
        );
        return new ComparisonOutcomeSummary(
            value.totalCount(), value.matchedCount(), value.excludedCount(),
            value.regressedCount(), value.improvedCount(),
            value.unchangedCount(), value.missingCount(), value.errorCount(),
            durationMs, value.attributedCost(), value.currency()
        );
    }

    private static Capabilities comparisonCapabilities(
        ComparisonView comparison,
        Capabilities capabilities
    ) {
        if (comparison.purpose() == ComparisonPurpose.APPROVAL) {
            return capabilities;
        }
        return new Capabilities(
            capabilities.canViewOracleRows(),
            capabilities.canCreateComparison(),
            capabilities.canCancelOrRetry(),
            false,
            false,
            false,
            capabilities.canAnnotate(),
            capabilities.canAdjudicate(),
            capabilities.canCurateGolden(),
            capabilities.earlyUiEnabled(),
            capabilities.fixtureModeAllowed(),
            capabilities.readModelEnabled(),
            capabilities.commandsEnabled(),
            capabilities.canonicalRoutesEnabled(),
            capabilities.reasonCodes()
        );
    }

    private List<MatrixCell> cells(
        CatalogEntry entry,
        List<MatrixColumn> columns,
        Map<UUID, ExecutionSummary> executions,
        String metric
    ) {
        List<MatrixCell> result = new ArrayList<>();
        ExecutionSummary previous = null;
        Double previousValue = null;
        for (MatrixColumn column : columns) {
            ExecutionSummary run = executions.get(column.operationalRunId());
            if (run == null) {
                result.add(new MatrixCell(
                    column.operationalRunId(), "MISSING", null, null,
                    false, "UNKNOWN", false, "EVALUATOR_NOT_IN_RUN",
                    entry.currentVersion().versionId(),
                    entry.currentVersion().version()
                ));
                continue;
            }
            boolean error = run.outcomeState() == OutcomeState.FAILED
                || "FAILED".equals(run.runStatus());
            Double value = matrixValue(run, metric);
            boolean comparable = previous == null || comparable(previous, run);
            String state = error ? "ERROR"
                : value == null ? "MISSING"
                : comparable ? "VALUE" : "INCOMPARABLE";
            Double delta = comparable && previousValue != null && value != null
                ? value - previousValue : null;
            String technical = technicalState(run);
            boolean blocker = "BLOCKED".equals(technical);
            String reason = error ? "OPERATIONAL_RUN_FAILED"
                : !comparable ? "EVALUATOR_VERSION_OR_SCHEMA_CHANGED"
                : blocker ? "OPERATIONAL_COVERAGE_OR_EXECUTION_BLOCKED"
                : null;
            result.add(new MatrixCell(
                column.operationalRunId(), state,
                "INCOMPARABLE".equals(state) ? null : value,
                delta, comparable, technical, blocker, reason,
                run.evaluatorVersionId(), run.evaluatorVersion()
            ));
            previous = run;
            previousValue = value;
        }
        return List.copyOf(result);
    }

    private ComparisonSummary summary(ComparisonView value) {
        return new ComparisonSummary(
            value.comparisonId(), value.type().name(), value.purpose().name(),
            value.status().name(), version(value.baseline()),
            version(value.candidate()), value.policyVersionId(),
            value.recommendation(), decision(value.latestDecision()),
            value.createdAt(), value.contentHash(), false,
            value.aggregateRevision(), value.failureCode()
        );
    }

    private SnapshotData snapshot(JsonNode value) {
        if (value == null || !value.isObject() || value.isEmpty()) {
            return SnapshotData.EMPTY;
        }
        try {
            return new SnapshotData(
                mapper.convertValue(
                    value.path("observations"),
                    new TypeReference<List<ObservationInput>>() { }
                ),
                mapper.convertValue(
                    value.path("effects"),
                    new TypeReference<List<SourceEffect>>() { }
                ),
                mapper.convertValue(
                    value.path("technicalFindings"),
                    new TypeReference<List<TechnicalGateFinding>>() { }
                ),
                value.path("comparable").asBoolean(false)
            );
        } catch (RuntimeException error) {
            throw new IllegalStateException(
                "Stored evaluator quality recommendation snapshot is invalid",
                error
            );
        }
    }

    private record SnapshotData(
        List<ObservationInput> observations,
        List<SourceEffect> effects,
        List<TechnicalGateFinding> findings,
        boolean comparable
    ) {
        private static final SnapshotData EMPTY = new SnapshotData(
            List.of(), List.of(), List.of(), false
        );

        private SnapshotData {
            observations = observations == null ? List.of()
                : List.copyOf(observations);
            effects = effects == null ? List.of() : List.copyOf(effects);
            findings = findings == null ? List.of() : List.copyOf(findings);
        }
    }

    private ObservationInput observation(
        SnapshotData snapshot,
        EvidenceSource source,
        ComparisonSide side
    ) {
        return snapshot.observations().stream()
            .filter(value -> value.source() == source && value.side() == side)
            .findFirst().orElse(null);
    }

    private List<MetricEstimate> metrics(ObservationInput observation) {
        return observation.metrics().values().stream()
            .sorted(Comparator.comparing(metric -> metric.metric().name()))
            .map(this::metric).toList();
    }

    private MetricEstimate metric(MetricEstimateV2 value) {
        return new MetricEstimate(
            value.metric().name(), value.status().name(), value.value(),
            value.numerator(), value.denominator(),
            value.confidenceInterval().lower(),
            value.confidenceInterval().upper(), unit(value.metric()),
            value.reasonCode() == null ? "ESTIMATE_DEFINED" : value.reasonCode(),
            value.effectiveSampleSize(), value.sampleSize(),
            value.confidenceLevel(), value.confidenceInterval().method(),
            value.weighted()
        );
    }

    private MetricDelta delta(SourceEffect effect) {
        return new MetricDelta(
            effect.metric().name(), effect.status().name(), effect.delta(),
            effect.deltaInterval().lower(), effect.deltaInterval().upper(),
            null,
            effect.deltaInterval().lower() == null
                ? effect.deltaInterval().method() : "PAIRED_BOOTSTRAP"
        );
    }

    private List<TechnicalGate> technicalGates(
        EvidenceSource source,
        ObservationInput candidate,
        List<TechnicalGateFinding> findings
    ) {
        List<MetricCode> standard = List.of(
            MetricCode.COVERAGE, MetricCode.DECISION_COVERAGE,
            MetricCode.ABSTAIN_RATE, MetricCode.ERROR_RATE,
            MetricCode.MISSING_RATE
        );
        List<TechnicalGate> result = new ArrayList<>();
        for (MetricCode code : standard) {
            MetricEstimateV2 estimate = candidate.metrics().get(code);
            TechnicalGateFinding finding = findings.stream()
                .filter(value -> value.source() == source && value.metric() == code)
                .findFirst().orElse(null);
            String status = finding != null && finding.blocking() ? "BLOCK"
                : estimate == null || estimate.status() != MetricStatus.DEFINED
                    ? "UNAVAILABLE" : "PASS";
            result.add(new TechnicalGate(
                code.name(), status, technicalLabel(code),
                estimate == null ? null : estimate.value(),
                finding == null ? null : finding.threshold(),
                finding == null
                    ? status.equals("PASS") ? code.name() + "_OK"
                        : code.name() + "_UNAVAILABLE"
                    : finding.reasonCode()
            ));
        }
        findings.stream()
            .filter(value -> value.source() == source)
            .filter(value -> !standard.contains(value.metric()))
            .forEach(value -> result.add(new TechnicalGate(
                value.metric().name(), value.blocking() ? "BLOCK" : "WARN",
                technicalLabel(value.metric()), value.candidateValue(),
                value.threshold(), value.reasonCode()
            )));
        return List.copyOf(result);
    }

    private EvidenceItem evidenceItem(
        String evaluator,
        ItemView item,
        boolean full
    ) {
        String candidate = output(item.candidateOutcome());
        String preview = inputPreview(item.inputSnapshot());
        String sourceRunHref = sourceRunHref(item.sourceRunId());
        String evidenceHref = evidenceHref(evaluator, item);
        if (!full) {
            return new RedactedEvidenceItem(
                "REDACTED_OPERATIONAL_EVIDENCE", item.itemId().toString(),
                item.source().name(), item.sourceRunId(), item.sourceRowId(),
                item.rowEvaluationId(), sourceRunHref, evidenceHref,
                preview, candidate,
                item.candidateErrorCode() == null
                    ? "Oracle и correctness скрыты политикой доступа."
                    : "Техническая ошибка выполнения: "
                        + safeCode(item.candidateErrorCode())
            );
        }
        String transition = item.transitionCode() == null
            ? item.classificationCode() : switch (item.transitionCode()) {
                case "REGRESSED" -> "REGRESSION";
                case "IMPROVED" -> "IMPROVEMENT";
                case "STAYED_CORRECT" -> "UNCHANGED_CORRECT";
                case "STAYED_INCORRECT" -> "UNCHANGED_INCORRECT";
                default -> item.transitionCode();
            };
        String reason = predictionReason(item.candidatePrediction(), evaluator);
        return new FullEvidenceItem(
            "FULL_ORACLE_EVIDENCE", item.itemId().toString(),
            item.source().name(), item.sourceRunId(), item.sourceRowId(),
            item.rowEvaluationId(), sourceRunHref, evidenceHref,
            transition, item.classificationCode(),
            preview, output(item.oracleOutcome()),
            item.baselineOutcome() == null ? null : output(item.baselineOutcome()),
            candidate, reason, item.sampleWeight()
        );
    }

    private String costStatus(SnapshotData snapshot) {
        List<CostAttributionStatus> statuses = snapshot.observations().stream()
            .filter(value -> value.side() == ComparisonSide.CANDIDATE)
            .map(ObservationInput::costAttributionStatus)
            .filter(Objects::nonNull).toList();
        if (statuses.isEmpty()) return CostAttributionStatus.UNAVAILABLE.name();
        boolean fullyCosted = statuses.stream().allMatch(status ->
            status == CostAttributionStatus.EXACT
                || status == CostAttributionStatus.ALLOCATED
        );
        if (fullyCosted) {
            return statuses.contains(CostAttributionStatus.ALLOCATED)
                ? CostAttributionStatus.ALLOCATED.name()
                : CostAttributionStatus.EXACT.name();
        }
        if (statuses.stream().allMatch(status ->
            status == CostAttributionStatus.NOT_CONFIGURED
        )) {
            return CostAttributionStatus.NOT_CONFIGURED.name();
        }
        if (statuses.stream().allMatch(status ->
            status == CostAttributionStatus.UNAVAILABLE
        )) {
            return CostAttributionStatus.UNAVAILABLE.name();
        }
        return CostAttributionStatus.PARTIAL.name();
    }

    private MatrixFilter matrixFilter(MatrixQuery query) {
        if (query == null || query.projectId() == null) {
            throw new PushQualityFailure(BAD_REQUEST, "PROJECT_ID_REQUIRED");
        }
        String valueMetric = validateMetric(query.metric(), true);
        String search = query.search() == null ? ""
            : query.search().trim().toLowerCase(Locale.ROOT);
        if (search.length() > 160) {
            throw new PushQualityFailure(BAD_REQUEST, "SEARCH_TOO_LONG");
        }
        return new MatrixFilter(
            days(query.windowDays()), runScope(query.runScope()), valueMetric,
            search, Boolean.TRUE.equals(query.changesOnly())
        );
    }

    private record MatrixFilter(
        int windowDays,
        String runScope,
        String metric,
        String search,
        boolean changesOnly
    ) {
        private Map<String, Object> canonical() {
            Map<String, Object> value = new LinkedHashMap<>();
            value.put("windowDays", windowDays);
            value.put("runScope", runScope);
            value.put("metric", metric);
            value.put("search", search);
            value.put("changesOnly", changesOnly);
            return value;
        }
    }

    private record MutableMatrixRow(
        CatalogEntry entry,
        List<MatrixCell> cells,
        LatestMarker marker,
        double severity
    ) {
    }

    private SnapshotToken decodeSnapshot(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return tokens.decode(raw);
        } catch (IllegalArgumentException error) {
            throw new PushQualityFailure(
                BAD_REQUEST, "INVALID_EVALUATOR_QUALITY_SNAPSHOT_TOKEN", error
            );
        }
    }

    private void validateSnapshot(
        SnapshotToken token,
        UUID projectId,
        String filterHash
    ) {
        if (token == null) return;
        if (!projectId.equals(token.projectId())
            || !filterHash.equals(token.filterHash())
            || token.columnLimit() != DEFAULT_COLUMN_LIMIT) {
            throw new PushQualityFailure(
                CONFLICT, "EVALUATOR_QUALITY_SNAPSHOT_SCOPE_MISMATCH"
            );
        }
        if (!token.expiresAt().isAfter(clock.instant())) {
            throw new PushQualityFailure(
                CONFLICT, "EVALUATOR_QUALITY_SNAPSHOT_EXPIRED"
            );
        }
    }

    private int offset(String cursor, String expectedDigest) {
        if (cursor == null || cursor.isBlank()) return 0;
        try {
            CursorToken decoded = tokens.decodeCursor(cursor);
            if (!expectedDigest.equals(decoded.snapshotDigest())) {
                throw new IllegalArgumentException("cursor scope mismatch");
            }
            return decoded.offset();
        } catch (IllegalArgumentException error) {
            throw new PushQualityFailure(
                BAD_REQUEST, "INVALID_EVALUATOR_QUALITY_CURSOR", error
            );
        }
    }

    private Mono<Void> authorize(UUID projectId) {
        return projects.requireProjectAccess(projectId)
            .then(permissions.require(PUSH_QUALITY_EVALUATION_READ));
    }

    private static boolean matchesSearch(CatalogEntry value, String search) {
        return search.isEmpty()
            || value.evaluatorCode().toLowerCase(Locale.ROOT).contains(search)
            || value.evaluatorName().toLowerCase(Locale.ROOT).contains(search)
            || value.familyCode().toLowerCase(Locale.ROOT).contains(search);
    }

    private static int days(Integer value) {
        int result = value == null ? 30 : value;
        if (result < 1 || result > 365) {
            throw new PushQualityFailure(BAD_REQUEST, "INVALID_WINDOW_DAYS");
        }
        return result;
    }

    private static int limit(Integer value) {
        int result = value == null ? DEFAULT_ROW_LIMIT : value;
        if (result < 1 || result > MAX_ROW_LIMIT) {
            throw new PushQualityFailure(BAD_REQUEST, "INVALID_PAGE_LIMIT");
        }
        return result;
    }

    private static String runScope(String value) {
        if (value == null || value.isBlank()) return "BATCH";
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        if (!Set.of("BATCH", "ALL", "CORRECTIONS").contains(normalized)) {
            throw new PushQualityFailure(BAD_REQUEST, "INVALID_RUN_SCOPE");
        }
        return normalized;
    }

    private static String validateMetric(String value, boolean matrix) {
        String normalized = value == null || value.isBlank()
            ? (matrix ? "OPERATIONAL_SCORE" : "F1")
            : value.trim().toUpperCase(Locale.ROOT);
        if (matrix) {
            if (!Set.of(
                "OPERATIONAL_SCORE", "OPERATIONAL_DELTA",
                "COVERAGE", "ERROR_RATE"
            ).contains(normalized)) {
                throw new PushQualityFailure(BAD_REQUEST, "INVALID_MATRIX_METRIC");
            }
        } else {
            try {
                MetricCode.valueOf(normalized);
            } catch (IllegalArgumentException error) {
                throw new PushQualityFailure(
                    BAD_REQUEST, "INVALID_QUALITY_METRIC", error
                );
            }
        }
        return normalized;
    }

    private static String evaluator(String value) {
        String result = value == null ? ""
            : value.trim().toUpperCase(Locale.ROOT);
        if (!result.matches("[A-Z][A-Z0-9_]{1,119}")) {
            throw new PushQualityFailure(BAD_REQUEST, "INVALID_EVALUATOR_CODE");
        }
        return result;
    }

    private static <T> Mono<T> notFound() {
        return Mono.error(new PushQualityFailure(
            NOT_FOUND, "EVALUATOR_QUALITY_RESOURCE_NOT_FOUND"
        ));
    }

    private static boolean comparable(
        ExecutionSummary previous,
        ExecutionSummary current
    ) {
        return previous.evaluatorVersionId().equals(current.evaluatorVersionId())
            && Objects.equals(
                previous.resultSchemaVersion(), current.resultSchemaVersion()
            );
    }

    private String operationalSegmentId(ExecutionSummary run) {
        return "operational:" + canonicalizer.sha256(Map.of(
            "evaluatorVersionId", run.evaluatorVersionId(),
            "resultSchemaVersion", Objects.toString(
                run.resultSchemaVersion(), "UNAVAILABLE"
            )
        ));
    }

    private String truthSegmentId(
        ComparisonView comparison,
        SnapshotData snapshot,
        List<EvidenceView> evidence
    ) {
        List<Map<String, Object>> sourceIdentity = evidence.stream()
            .sorted(Comparator.comparing(value -> value.source().name()))
            .map(value -> {
                Map<String, Object> identity = new LinkedHashMap<>();
                identity.put("source", value.source().name());
                identity.put("populationFingerprint", value.populationFingerprint());
                identity.put("samplingDesignDigest", Objects.toString(
                    value.samplingDesignDigest(), "NONE"
                ));
                return Map.copyOf(identity);
            }).toList();
        List<Map<String, Object>> methodIdentity = snapshot.observations().stream()
            .filter(value -> value.side() == ComparisonSide.CANDIDATE)
            .sorted(Comparator.comparing(value -> value.source().name()))
            .map(value -> Map.<String, Object>of(
                "source", value.source().name(),
                "projectorVersion", Objects.toString(
                    value.projectorVersion(), "UNAVAILABLE"
                ),
                "calculatorVersion", Objects.toString(
                    value.calculatorVersion(), "UNAVAILABLE"
                ),
                "statisticalMethodVersion", Objects.toString(
                    value.statisticalMethodVersion(), "UNAVAILABLE"
                )
            )).toList();
        return "truth:" + canonicalizer.sha256(Map.of(
            "candidateVersionId", comparison.candidate().versionId(),
            "candidateArtifactDigest", comparison.candidate().artifactDigest(),
            "sources", sourceIdentity,
            "methods", methodIdentity
        ));
    }

    private static String sourceRunHref(UUID sourceRunId) {
        return sourceRunId == null ? null
            : "/ai-agent-testing/push-quality/" + sourceRunId;
    }

    private static String evidenceHref(String evaluator, ItemView item) {
        if (item.sourceRunId() == null || item.sourceRowId() == null
            || item.rowEvaluationId() == null) {
            return null;
        }
        return "/ai-agent-testing/push-quality/" + item.sourceRunId()
            + "/rows/" + item.sourceRowId()
            + "/next/evaluations/" + item.rowEvaluationId()
            + "?evaluatorCode=" + evaluator
            + "#push-row-next-evidence";
    }

    private static Double matrixValue(ExecutionSummary value, String metric) {
        return switch (metric) {
            case "COVERAGE" -> coverage(value);
            case "ERROR_RATE" -> value.outcomeState() == OutcomeState.FAILED
                ? 1.0 : 0.0;
            default -> operationalScore(value);
        };
    }

    private static Double operationalScore(ExecutionSummary value) {
        if (value.averageScore() != null) {
            return value.averageScore().doubleValue();
        }
        if (value.totalRows() <= 0) return null;
        return Math.max(0, Math.min(1,
            1.0 - (double) value.findingCount() / value.totalRows()
        ));
    }

    private static Double coverage(ExecutionSummary value) {
        if (value.scoreCoverage() != null) {
            return value.scoreCoverage().doubleValue();
        }
        if (value.totalRows() <= 0) return null;
        return Math.max(0, Math.min(1,
            (double) value.processedRows() / value.totalRows()
        ));
    }

    private static String technicalState(ExecutionSummary value) {
        if (value.outcomeState() == OutcomeState.FAILED
            || "FAILED".equals(value.runStatus())) return "BLOCKED";
        Double coverage = coverage(value);
        if (coverage != null && coverage < 0.90) return "BLOCKED";
        if (coverage != null && coverage < 0.95
            || value.outcomeState() == OutcomeState.INCOMPLETE) return "WARNING";
        return coverage == null ? "UNKNOWN" : "HEALTHY";
    }

    private VersionRef version(VersionView value) {
        return value == null ? null : new VersionRef(
            value.versionId(), value.version(), value.artifactDigest(),
            value.label()
        );
    }

    private PolicyRef policy(PolicyView value) {
        return new PolicyRef(
            value.policyVersionId(), value.version(), value.label(),
            value.published()
        );
    }

    private EvidenceRevision evidence(EvidenceView value) {
        return new EvidenceRevision(
            value.source().name(), value.oracleAuthorityModel().name(),
            value.revisionId(), value.datasetId(),
            value.populationFingerprint(), value.source() == EvidenceSource.GOLDEN
                ? value.manifestDigest() : value.samplingDesignDigest(),
            value.labelStatus(), value.labeledCount(), value.targetCount(),
            value.remainingCount(), value.effectiveSampleSize()
        );
    }

    private Decision decision(DecisionView value) {
        return value == null ? null : new Decision(
            humanVerdict(value.verdict()), value.rationale(), value.actor(),
            value.decidedAt(), value.eventId()
        );
    }

    private static String humanVerdict(String value) {
        if (value == null) return null;
        return switch (value) {
            case "APPROVED" -> "APPROVE";
            case "REJECTED" -> "REJECT";
            case "NEEDS_MORE_DATA" -> "NEEDS_MORE_EVIDENCE";
            case "REVOKED" -> "REVOKE";
            default -> value;
        };
    }

    private static String unit(MetricCode metric) {
        return switch (metric) {
            case TRUE_POSITIVES, FALSE_POSITIVES, TRUE_NEGATIVES,
                 FALSE_NEGATIVES, ABSTAINED -> "count";
            case LATENCY_P50_MS, LATENCY_P95_MS, LATENCY_P99_MS,
                 LATENCY_TOTAL_MS -> "ms";
            case INPUT_TOKENS, OUTPUT_TOKENS, CACHED_TOKENS,
                 REASONING_TOKENS, TOTAL_TOKENS -> "tokens";
            case COST -> "currency";
            default -> "ratio";
        };
    }

    private static String technicalLabel(MetricCode metric) {
        return switch (metric) {
            case COVERAGE -> "Coverage";
            case DECISION_COVERAGE -> "Decision coverage";
            case ABSTAIN_RATE -> "Abstain rate";
            case ERROR_RATE -> "Execution errors";
            case MISSING_RATE -> "Missing outputs";
            default -> metric.name();
        };
    }

    private static String comparabilityReason(ComparisonView value) {
        return value.recommendationReasons().stream()
            .filter(reason -> reason.contains("FINGERPRINT")
                || reason.contains("INCOMPARABLE")
                || reason.contains("LINEAGE"))
            .findFirst().orElse(value.status() == ComparisonStatus.READY
                ? "COMPARISON_INCOMPARABLE" : "COMPARISON_NOT_READY");
    }

    private static String inputPreview(JsonNode input) {
        if (input == null || !input.isObject()) return "Контент недоступен";
        List<String> fields = List.of(
            "title", "pushTitle", "description", "pushBody",
            "insightTitle", "insightDescription"
        );
        String value = fields.stream().map(input::path)
            .filter(JsonNode::isTextual).map(JsonNode::asText)
            .filter(text -> !text.isBlank())
            .collect(Collectors.joining("\n"));
        if (value.isBlank()) value = "Структурированная строка";
        value = value.replaceAll("[\\p{Cntrl}&&[^\\n\\t]]", " ").trim();
        return value.length() <= 600 ? value : value.substring(0, 597) + "…";
    }

    private static String output(String outcome) {
        if (outcome == null) return null;
        return switch (outcome) {
            case "POSITIVE" -> "FAIL";
            case "NEGATIVE" -> "PASS";
            default -> outcome;
        };
    }

    private static String predictionReason(JsonNode prediction, String evaluator) {
        if (prediction == null) return "Выход модели отсутствует.";
        JsonNode value = prediction.path(evaluator);
        for (String field : List.of("reason", "rationale", "explanation")) {
            JsonNode text = value.path(field);
            if (text.isTextual() && !text.asText().isBlank()) {
                String result = text.asText().trim();
                return result.length() <= 1000
                    ? result : result.substring(0, 997) + "…";
            }
        }
        JsonNode decision = value.path("decision");
        return decision.isTextual()
            ? "Решение проверки: " + decision.asText()
            : "Структурированный выход проверки сохранён.";
    }

    private static String safeCode(String value) {
        return value != null && value.matches("[A-Z][A-Z0-9_]{1,119}")
            ? value : "EXECUTION_FAILED";
    }
}
