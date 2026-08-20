package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.AggregateFacts;
import com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.AssociationRequest;
import com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.AssociationResponse;
import com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.Capabilities;
import com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.ClusterCapability;
import com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.Comparability;
import com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.Evaluator;
import com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.FacetOption;
import com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.Facets;
import com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.MetricScale;
import com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.OccurrenceFacts;
import com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.OccurrencesResponse;
import com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.Pair;
import com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.PairFacts;
import com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.Population;
import com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.ProblemPolicy;
import com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.RankedPair;
import com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.RunCandidate;
import com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.Scales;
import com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.Selection;
import com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.Snapshot;
import com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.SupportRange;
import com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.SupportRules;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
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
import static com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.CONTRACT_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.DEFAULT_MINIMUM_SUPPORT_ROWS;
import static com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.DEFAULT_MINIMUM_SUPPORT_RUNS;
import static com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.DEFAULT_PROBLEM_THRESHOLD;
import static com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.MAXIMUM_SUPPORT_ROWS;
import static com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.MAXIMUM_SUPPORT_RUNS;
import static com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.POLICY_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.coProblemRate;
import static com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.jaccard;
import static com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.lift;

/**
 * Builds one immutable association snapshot for a committed population and
 * keeps only the bounded context required by lazy pair-detail requests.
 */
@Service
public final class PushProblemAssociationService {

    private static final Duration SNAPSHOT_TTL = Duration.ofMinutes(15);
    private static final int MAX_SNAPSHOTS = 256;
    private static final int MAX_RANKED_PAIRS = 200;

    private final PushProjectScopeAuthorizer authorizer;
    private final PushProblemAssociationQueryPort queries;
    private final Map<String, SnapshotContext> snapshots =
        new ConcurrentHashMap<>();

    public PushProblemAssociationService(
        PushProjectScopeAuthorizer authorizer,
        PushProblemAssociationQueryPort queries
    ) {
        this.authorizer = Objects.requireNonNull(authorizer, "authorizer");
        this.queries = Objects.requireNonNull(queries, "queries");
    }

    public Mono<AssociationResponse> associations(
        UUID projectId,
        AssociationRequest request
    ) {
        Objects.requireNonNull(request, "request");
        return authorizer.requireProjectAccess(projectId)
            .then(queries.findCandidateRuns(
                projectId,
                request.from(),
                request.to()
            ))
            .flatMap(candidates -> build(projectId, request, candidates));
    }

    public Mono<OccurrencesResponse> occurrences(
        UUID projectId,
        String snapshotToken,
        String firstEvaluatorCode,
        String secondEvaluatorCode,
        int page,
        int size
    ) {
        if (page < 0 || size < 1 || size > 100) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST,
                "page должен быть >= 0, size — в диапазоне 1..100"
            ));
        }
        return authorizer.requireProjectAccess(projectId)
            .then(Mono.defer(() -> {
                cleanupSnapshots();
                SnapshotContext context = snapshots.get(snapshotToken);
                if (context == null || context.expiresAt().isBefore(Instant.now())) {
                    snapshots.remove(snapshotToken);
                    return Mono.error(new PushQualityFailure(
                        GONE,
                        "Снимок связанных проблем истёк. Обновите матрицу."
                    ));
                }
                if (!context.projectId().equals(projectId)) {
                    return Mono.error(new PushQualityFailure(
                        NOT_FOUND,
                        "Снимок связанных проблем не найден"
                    ));
                }
                PairSelection pair = pair(
                    context.response(),
                    firstEvaluatorCode,
                    secondEvaluatorCode
                );
                return queries.findOccurrences(
                        projectId,
                        context.runIds(),
                        pair.left().evaluatorCode(),
                        pair.right().evaluatorCode(),
                        context.rowVerdicts(),
                        DEFAULT_PROBLEM_THRESHOLD,
                        page,
                        size
                    )
                    .map(facts -> occurrenceResponse(
                        context,
                        pair,
                        page,
                        size,
                        facts
                    ));
            }));
    }

    private Mono<AssociationResponse> build(
        UUID projectId,
        AssociationRequest request,
        List<RunCandidate> candidates
    ) {
        List<RunCandidate> preselected = candidates.stream()
            .filter(run -> request.runTypes().contains(run.runType()))
            .filter(run -> request.profileId() == null
                || request.profileId().equals(run.profileId()))
            .filter(run -> request.source() == null
                || request.source().equals(run.source()))
            .toList();
        String segmentId = selectedSegment(request.segmentId(), preselected);
        if (request.segmentId() != null
            && preselected.stream().noneMatch(run ->
                request.segmentId().equals(run.segmentId()))) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST,
                "Выбранная группа сравнения недоступна для текущих фильтров"
            ));
        }
        List<RunCandidate> included = preselected.stream()
            .filter(run -> Objects.equals(segmentId, run.segmentId()))
            .sorted(Comparator.comparing(RunCandidate::completedAt))
            .toList();
        UUID catalogRunId = included.isEmpty()
            ? null
            : included.getLast().runId();
        Mono<AggregateFacts> aggregate = included.isEmpty()
            ? Mono.just(new AggregateFacts(
                0, 0, 0, 0, 0, true, List.of(), List.of()
            ))
            : queries.aggregate(
                projectId,
                included.stream().map(RunCandidate::runId).toList(),
                catalogRunId,
                request.rowVerdicts(),
                DEFAULT_PROBLEM_THRESHOLD
            );
        return aggregate.map(facts -> response(
            projectId,
            request,
            candidates,
            included,
            segmentId,
            facts
        ));
    }

    private AssociationResponse response(
        UUID projectId,
        AssociationRequest request,
        List<RunCandidate> candidates,
        List<RunCandidate> included,
        String segmentId,
        AggregateFacts facts
    ) {
        if (!facts.compatibleBindings()) {
            throw new PushQualityFailure(
                CONFLICT,
                "Версии проверок внутри группы сравнения различаются"
            );
        }
        Map<Integer, Evaluator> evaluatorsByOrdinal = facts.evaluators().stream()
            .map(item -> new Evaluator(
                item.ordinal(),
                item.evaluatorCode(),
                item.evaluatorName(),
                item.evaluatorDescription(),
                item.evaluatorVersion(),
                item.evaluatorFingerprint(),
                item.familyCode(),
                item.scoreGroupId(),
                macroGroup(item.familyCode()),
                item.eligibleRows(),
                item.problemRows(),
                coProblemRate(item.problemRows(), item.eligibleRows())
            ))
            .collect(Collectors.toMap(
                Evaluator::ordinal,
                value -> value,
                (left, right) -> left,
                LinkedHashMap::new
            ));
        List<Pair> allPairs = facts.pairs().stream()
            .map(item -> pair(item, request))
            .toList();
        List<Pair> ranked = allPairs.stream()
            .filter(item -> !item.lowSupport())
            .sorted(pairComparator(evaluatorsByOrdinal))
            .limit(MAX_RANKED_PAIRS)
            .toList();
        List<RankedPair> rankedPairs = java.util.stream.IntStream
            .range(0, ranked.size())
            .mapToObj(index -> new RankedPair(
                ranked.get(index).leftOrdinal(),
                ranked.get(index).rightOrdinal(),
                index + 1
            ))
            .toList();
        Instant generatedAt = Instant.now();
        Instant watermark = included.stream()
            .map(RunCandidate::updatedAt)
            .max(Comparator.naturalOrder())
            .orElse(request.to());
        String token = snapshotToken(
            projectId,
            request,
            segmentId,
            watermark,
            facts
        );
        Instant expiresAt = generatedAt.plus(SNAPSHOT_TTL);
        String configurationFingerprint = included.stream()
            .map(RunCandidate::configurationFingerprint)
            .filter(Objects::nonNull)
            .findFirst()
            .orElse(null);
        AssociationResponse response = new AssociationResponse(
            CONTRACT_VERSION,
            projectId,
            new Snapshot(token, generatedAt, watermark, expiresAt),
            new Selection(
                request.from(),
                request.to(),
                segmentId,
                request.profileId(),
                request.source(),
                request.runTypes().stream().sorted().toList(),
                request.rowVerdicts().stream().sorted().toList(),
                request.minimumSupportRows(),
                request.minimumSupportRuns(),
                request.includeLowSupport()
            ),
            new Population(
                candidates.size(),
                included.size(),
                candidates.size() - included.size(),
                facts.rowObservations(),
                facts.observedResults(),
                facts.eligibleResults(),
                facts.expectedResults(),
                facts.evaluatorCount()
            ),
            new Comparability(
                included.isEmpty()
                    ? "NO_DATA"
                    : configurationFingerprint == null
                    ? "UNKNOWN"
                    : "COMPARABLE",
                segmentId,
                configurationFingerprint,
                excludedReasons(candidates, included, request, segmentId)
            ),
            new ProblemPolicy(
                POLICY_VERSION,
                "LOW_SCORE_OR_FINDING",
                DEFAULT_PROBLEM_THRESHOLD,
                "ANALYTICS_POLICY",
                "FILTER_ONLY",
                "EXCLUDED"
            ),
            scales(request.minimumSupportRows(), allPairs),
            new SupportRules(
                new SupportRange(
                    1,
                    MAXIMUM_SUPPORT_ROWS,
                    DEFAULT_MINIMUM_SUPPORT_ROWS
                ),
                new SupportRange(
                    1,
                    MAXIMUM_SUPPORT_RUNS,
                    DEFAULT_MINIMUM_SUPPORT_RUNS
                )
            ),
            List.copyOf(evaluatorsByOrdinal.values()),
            allPairs,
            rankedPairs,
            new ClusterCapability(false, null, null, List.of()),
            facets(candidates),
            new Capabilities(false, false)
        );
        cleanupSnapshots();
        snapshots.put(token, new SnapshotContext(
            projectId,
            expiresAt,
            included.stream().map(RunCandidate::runId).toList(),
            request.rowVerdicts(),
            response
        ));
        boundSnapshots();
        return response;
    }

    private static Pair pair(PairFacts item, AssociationRequest request) {
        boolean lowSupport = item.coAffectedRows()
            < request.minimumSupportRows()
            || item.supportRuns() < request.minimumSupportRuns();
        return new Pair(
            item.leftOrdinal(),
            item.rightOrdinal(),
            item.eligibleRows(),
            item.leftProblemRows(),
            item.rightProblemRows(),
            item.coAffectedRows(),
            item.unionProblemRows(),
            coProblemRate(item.coAffectedRows(), item.eligibleRows()),
            jaccard(item.coAffectedRows(), item.unionProblemRows()),
            lift(
                item.coAffectedRows(),
                item.leftProblemRows(),
                item.rightProblemRows(),
                item.eligibleRows()
            ),
            item.supportRuns(),
            item.latestOccurrenceAt(),
            lowSupport
        );
    }

    private static Comparator<Pair> pairComparator(
        Map<Integer, Evaluator> evaluators
    ) {
        Comparator<BigDecimal> decimal = Comparator.nullsLast(
            Comparator.reverseOrder()
        );
        return Comparator.comparing(Pair::jaccard, decimal)
            .thenComparing(Pair::coAffectedRows, Comparator.reverseOrder())
            .thenComparing(Pair::supportRuns, Comparator.reverseOrder())
            .thenComparing(pair -> code(evaluators, pair.leftOrdinal()))
            .thenComparing(pair -> code(evaluators, pair.rightOrdinal()));
    }

    private static String code(Map<Integer, Evaluator> values, int ordinal) {
        Evaluator evaluator = values.get(ordinal);
        return evaluator == null ? "" : evaluator.evaluatorCode();
    }

    private static PairSelection pair(
        AssociationResponse response,
        String firstCode,
        String secondCode
    ) {
        if (firstCode == null || secondCode == null
            || firstCode.equals(secondCode)) {
            throw new PushQualityFailure(
                BAD_REQUEST,
                "Нужны две разные проверки"
            );
        }
        Evaluator first = response.evaluators().stream()
            .filter(item -> item.evaluatorCode().equals(firstCode))
            .findFirst()
            .orElseThrow(() -> new PushQualityFailure(
                NOT_FOUND,
                "Проверка не входит в снимок"
            ));
        Evaluator second = response.evaluators().stream()
            .filter(item -> item.evaluatorCode().equals(secondCode))
            .findFirst()
            .orElseThrow(() -> new PushQualityFailure(
                NOT_FOUND,
                "Проверка не входит в снимок"
            ));
        Evaluator left = first.ordinal() < second.ordinal() ? first : second;
        Evaluator right = first.ordinal() < second.ordinal() ? second : first;
        Pair pair = response.pairs().stream()
            .filter(item -> item.leftOrdinal() == left.ordinal()
                && item.rightOrdinal() == right.ordinal())
            .findFirst()
            .orElseThrow(() -> new PushQualityFailure(
                NOT_FOUND,
                "Пара не входит в снимок"
            ));
        return new PairSelection(left, right, pair);
    }

    private static OccurrencesResponse occurrenceResponse(
        SnapshotContext context,
        PairSelection pair,
        int page,
        int size,
        OccurrenceFacts facts
    ) {
        long totalPages = facts.totalItems() / size
            + (facts.totalItems() % size == 0 ? 0 : 1);
        return new OccurrencesResponse(
            CONTRACT_VERSION,
            context.projectId(),
            context.response().snapshot().token(),
            pair.pair(),
            pair.left(),
            pair.right(),
            page,
            size,
            facts.totalItems(),
            totalPages,
            facts.runs(),
            facts.leftExcludedStatusCounts(),
            facts.rightExcludedStatusCounts(),
            facts.items()
        );
    }

    private static String selectedSegment(
        String requested,
        List<RunCandidate> candidates
    ) {
        if (requested != null) {
            return requested;
        }
        return candidates.stream()
            .max(Comparator.comparing(RunCandidate::completedAt))
            .map(RunCandidate::segmentId)
            .orElse(null);
    }

    private static Map<String, Long> excludedReasons(
        List<RunCandidate> candidates,
        List<RunCandidate> included,
        AssociationRequest request,
        String segmentId
    ) {
        Set<UUID> includedIds = included.stream()
            .map(RunCandidate::runId)
            .collect(Collectors.toSet());
        Map<String, Long> counts = new LinkedHashMap<>();
        for (RunCandidate run : candidates) {
            if (includedIds.contains(run.runId())) {
                continue;
            }
            String reason;
            if ("ROW_CORRECTION".equals(run.runType())) {
                reason = "ROW_CORRECTION_EXCLUDED";
            } else if (!request.runTypes().contains(run.runType())) {
                reason = "RUN_TYPE_FILTER";
            } else if (request.profileId() != null
                && !request.profileId().equals(run.profileId())) {
                reason = "PROFILE_FILTER";
            } else if (request.source() != null
                && !request.source().equals(run.source())) {
                reason = "SOURCE_FILTER";
            } else if (!Objects.equals(segmentId, run.segmentId())) {
                reason = "OTHER_SEGMENT";
            } else {
                reason = "NOT_INCLUDED";
            }
            counts.merge(reason, 1L, Long::sum);
        }
        return counts;
    }

    private static Facets facets(List<RunCandidate> candidates) {
        List<RunCandidate> supported = candidates.stream()
            .filter(run -> !"ROW_CORRECTION".equals(run.runType()))
            .toList();
        return new Facets(
            facet(
                supported,
                RunCandidate::segmentId,
                run -> "Группа " + run.segmentId().replace("segment-", ""),
                RunCandidate::configurationFingerprint
            ),
            facet(
                supported.stream().filter(run -> run.profileId() != null).toList(),
                run -> run.profileId().toString(),
                run -> run.profileName() + " · v" + run.profileVersion(),
                ignored -> null
            ),
            facet(
                supported,
                RunCandidate::source,
                run -> sourceLabel(run.source()),
                ignored -> null
            ),
            facet(
                supported,
                RunCandidate::runType,
                run -> runTypeLabel(run.runType()),
                ignored -> null
            )
        );
    }

    private static List<FacetOption> facet(
        List<RunCandidate> values,
        java.util.function.Function<RunCandidate, String> id,
        java.util.function.Function<RunCandidate, String> label,
        java.util.function.Function<RunCandidate, String> fingerprint
    ) {
        Map<String, List<RunCandidate>> grouped = values.stream()
            .collect(Collectors.groupingBy(
                id,
                LinkedHashMap::new,
                Collectors.toList()
            ));
        return grouped.entrySet().stream()
            .map(entry -> {
                RunCandidate latest = entry.getValue().stream()
                    .max(Comparator.comparing(RunCandidate::completedAt))
                    .orElseThrow();
                return new FacetOption(
                    entry.getKey(),
                    label.apply(latest),
                    entry.getValue().size(),
                    latest.completedAt(),
                    fingerprint.apply(latest)
                );
            })
            .sorted(Comparator.comparing(
                FacetOption::latestAt,
                Comparator.nullsLast(Comparator.reverseOrder())
            ))
            .toList();
    }

    private static Scales scales(int minimumSupportRows, List<Pair> pairs) {
        long maximum = pairs.stream()
            .mapToLong(Pair::coAffectedRows)
            .max()
            .orElse(minimumSupportRows * 4L);
        List<BigDecimal> countBoundaries = new ArrayList<>();
        for (long value : List.of(
            0L,
            (long) minimumSupportRows,
            minimumSupportRows * 2L,
            minimumSupportRows * 4L,
            Math.max(maximum, minimumSupportRows * 8L)
        )) {
            BigDecimal boundary = BigDecimal.valueOf(value);
            if (countBoundaries.isEmpty()
                || countBoundaries.getLast().compareTo(boundary) < 0) {
                countBoundaries.add(boundary);
            }
        }
        return new Scales(
            new MetricScale(
                "FIXED",
                decimals("0", "0.15", "0.3", "0.5", "0.75", "1")
            ),
            new MetricScale("POPULATION_STEPS", countBoundaries),
            new MetricScale(
                "FIXED_AROUND_ONE",
                decimals("0", "0.75", "1.25", "1.75", "2.5", "1000000000")
            )
        );
    }

    private static List<BigDecimal> decimals(String... values) {
        return java.util.Arrays.stream(values).map(BigDecimal::new).toList();
    }

    private static String macroGroup(String familyCode) {
        return switch (familyCode == null
            ? ""
            : familyCode.toUpperCase(Locale.ROOT)) {
            case "LENGTH", "COMPOSITION", "INDEPENDENCE" -> "STRUCTURE";
            case "LEXICON", "REPETITION", "STYLE" -> "LANGUAGE_STYLE";
            case "PUNCTUATION", "FORMAT", "EMOJI" -> "PRESENTATION";
            case "ADDRESS", "CALENDAR", "COUNTRY", "CULTURE", "NUMBERS" ->
                "CONTEXT_DATA";
            case "CALL_TO_ACTION", "PROMO", "BRAND" -> "MARKETING_BRAND";
            case "HEALTH", "ALCOHOL", "ETHICS" -> "SAFETY_ETHICS";
            default -> "OTHER";
        };
    }

    private static String runTypeLabel(String value) {
        return switch (value) {
            case "INITIAL" -> "Первичная проверка";
            case "FULL_RESCORE" -> "Полный пересчёт";
            case "ROW_CORRECTION" -> "Коррекция строки";
            default -> value;
        };
    }

    private static String sourceLabel(String value) {
        if (value == null || value.isBlank() || "unknown".equals(value)) {
            return "Источник не указан";
        }
        String normalized = value.replace('\\', '/');
        int separator = normalized.lastIndexOf('/');
        return separator >= 0 ? normalized.substring(separator + 1) : normalized;
    }

    private static String snapshotToken(
        UUID projectId,
        AssociationRequest request,
        String segmentId,
        Instant watermark,
        AggregateFacts facts
    ) {
        String material = String.join("|",
            projectId.toString(),
            request.from().toString(),
            request.to().toString(),
            String.valueOf(segmentId),
            String.valueOf(request.profileId()),
            String.valueOf(request.source()),
            request.runTypes().stream().sorted().collect(Collectors.joining(",")),
            request.rowVerdicts().stream().sorted().collect(Collectors.joining(",")),
            String.valueOf(request.minimumSupportRows()),
            String.valueOf(request.minimumSupportRuns()),
            String.valueOf(request.includeLowSupport()),
            watermark.toString(),
            String.valueOf(facts.rowObservations()),
            String.valueOf(facts.observedResults()),
            String.valueOf(facts.pairs().size())
        );
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(
                material.getBytes(StandardCharsets.UTF_8)
            );
            return java.util.HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private void cleanupSnapshots() {
        Instant now = Instant.now();
        snapshots.entrySet().removeIf(entry ->
            entry.getValue().expiresAt().isBefore(now)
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

    private record SnapshotContext(
        UUID projectId,
        Instant expiresAt,
        List<UUID> runIds,
        Set<String> rowVerdicts,
        AssociationResponse response
    ) {

        private SnapshotContext {
            runIds = List.copyOf(runIds);
            rowVerdicts = Set.copyOf(rowVerdicts);
        }
    }

    private record PairSelection(
        Evaluator left,
        Evaluator right,
        Pair pair
    ) {
    }
}
