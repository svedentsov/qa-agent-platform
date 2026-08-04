package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.port.evaluation.PushRunRepositoryPort;
import com.svedentsov.qa.pushquality.application.PushQualityFailure
        .FailureKind;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Run;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPageLimits;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.CompareResponse;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.DashboardPayload;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.DashboardResponse;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.MetricComparison;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.MetricResult;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.PushEvaluationFilter;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.SnapshotDraft;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.SnapshotIdentity;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.SnapshotRowsPage;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.SnapshotSelection;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.SnapshotSource;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.SnapshotTokenRecord;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.StoredSnapshot;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.TrendPoint;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.TrendResponse;
import com.svedentsov.qa.pushquality.domain.PushProjectOperationalObservation;
import com.svedentsov.qa.pushquality.domain.PushProjectOperationalObservation.Kind;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort
        .DashboardCacheStatus;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort
        .OperationStatus;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort
        .SnapshotStaleReason;
import com.svedentsov.qa.shared.exception.NotFoundException;
import com.svedentsov.qa.shared.reactive.BackgroundTaskSupervisor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

import static com.svedentsov.qa.pushquality.domain.PushMetricContracts.FILTER_SCHEMA_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushMetricContracts.METRIC_CATALOG_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushMetricContracts.METRIC_DEFINITION_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushMetricContracts.stableSnapshotId;

/**
 * Single server-side source for dashboard, snapshot-bound rows, trends and
 * run comparisons.
 */
@Service
public final class PushMetricQueryService {

    private static final Duration SNAPSHOT_TTL = Duration.ofMinutes(15);
    private static final Duration QUERY_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration MAX_TREND_RANGE = Duration.ofDays(90);

    private final PushProjectScopeAuthorizer authorizer;
    private final PushRunRepositoryPort runs;
    private final PushMetricQueryPort repository;
    private final PushMetricDefinitionRegistry registry;
    private final PushMetricSnapshotAssembler assembler;
    private final PushDashboardTokenPort tokens;
    private final Clock clock;
    private final PushQualityMetricsPort metrics;
    private final PushProjectOperationalObservationPort observations;
    private final BackgroundTaskSupervisor backgroundTasks;

    @Autowired
    public PushMetricQueryService(
            PushProjectScopeAuthorizer authorizer,
            PushRunRepositoryPort runs,
            PushMetricQueryPort repository,
            PushMetricDefinitionRegistry registry,
            PushMetricSnapshotAssembler assembler,
            PushDashboardTokenPort tokens,
            Clock clock,
            PushQualityMetricsPort metrics,
            PushProjectOperationalObservationPort observations,
            BackgroundTaskSupervisor backgroundTasks
    ) {
        this.authorizer = authorizer;
        this.runs = runs;
        this.repository = repository;
        this.registry = registry;
        this.assembler = assembler;
        this.tokens = tokens;
        this.clock = clock;
        this.metrics = metrics;
        this.observations = observations;
        this.backgroundTasks = backgroundTasks;
    }

    public PushMetricQueryService(
            PushProjectScopeAuthorizer authorizer,
            PushRunRepositoryPort runs,
            PushMetricQueryPort repository,
            PushMetricDefinitionRegistry registry,
            PushMetricSnapshotAssembler assembler,
            PushDashboardTokenPort tokens,
            Clock clock,
            PushQualityMetricsPort metrics
    ) {
        this(
                authorizer,
                runs,
                repository,
                registry,
                assembler,
                tokens,
                clock,
                metrics,
                PushProjectOperationalObservationPort.noop(),
                null
        );
    }

    public Mono<DashboardResponse> dashboard(
            UUID runId,
            PushEvaluationFilter filter
    ) {
        return dashboard(runId, (String) null, filter);
    }

    /**
     * Loads a dashboard snapshot, optionally anchored to the immutable
     * decision/data cutoffs encoded by a previously issued snapshot token.
     *
     * <p>The anchor deliberately does not need to have the same filter. It
     * identifies the old decision projection, while the requested filter gets
     * its own snapshot and token within that projection. This keeps dashboard
     * drill-down, rows and exports mutually consistent after a concurrent
     * manual review. Passing no anchor is the explicit refresh path and uses
     * the current run decision version.</p>
     */
    public Mono<DashboardResponse> dashboard(
            UUID runId,
            String snapshotAnchorToken,
            PushEvaluationFilter filter
    ) {
        PushEvaluationFilter normalized = filter == null
                ? PushEvaluationFilter.unfiltered()
                : filter;
        return authorizedRun(runId)
                .flatMap(run -> snapshotAnchorToken == null
                        || snapshotAnchorToken.isBlank()
                        ? dashboard(
                                run.projectId(),
                                run.id(),
                                normalized
                        )
                        : anchoredDashboard(
                                run.projectId(),
                                run.id(),
                                snapshotAnchorToken,
                                normalized
                        ));
    }

    public Mono<SnapshotRowsPage> rows(
            UUID runId,
            String snapshotToken,
            PushEvaluationFilter filter,
            int page,
            int size
    ) {
        PushEvaluationFilter normalized = filter == null
                ? PushEvaluationFilter.unfiltered()
                : filter;
        if (page < 0
                || size < 1
                || size > PushEvaluationPageLimits.ROWS_MAX_PAGE_SIZE) {
            return Mono.error(new IllegalArgumentException(
                    "page must be non-negative and size between 1 and 200"
            ));
        }
        return authorizedRun(runId)
                .flatMap(run -> {
                    Mono<SnapshotSelection> selected =
                            snapshotToken == null
                                    || snapshotToken.isBlank()
                                    ? dashboard(
                                            run.projectId(),
                                            run.id(),
                                            normalized
                                    ).map(response -> selection(
                                            run.projectId(),
                                            normalized,
                                            tokens.hash(
                                                    response.snapshotToken()
                                            ),
                                            response.snapshot()
                                    ))
                                    : selection(
                                            run.projectId(),
                                            run.id(),
                                            snapshotToken,
                                            normalized
                                    );
                    return selected.flatMap(selection ->
                            repository.findRows(
                                            selection,
                                            page,
                                            size
                                    )
                                    .switchIfEmpty(Mono.error(notFound()))
                                    .map(rows -> new SnapshotRowsPage(
                                            selection.decisionVersion(),
                                            selection.reviewCutoff(),
                                            selection.dataWatermark(),
                                            selection.filterFingerprint(),
                                            normalized.asMap(),
                                            selection
                                                    .tokenHashReference(),
                                            selection.current(),
                                            rows
                                    )));
                });
    }

    public Mono<SnapshotSelection> selection(
            UUID runId,
            String snapshotToken,
            PushEvaluationFilter filter
    ) {
        PushEvaluationFilter normalized = filter == null
                ? PushEvaluationFilter.unfiltered()
                : filter;
        return authorizedRun(runId).flatMap(run ->
                snapshotToken == null || snapshotToken.isBlank()
                        ? dashboard(
                                run.projectId(),
                                run.id(),
                                normalized
                        ).map(response -> selection(
                                run.projectId(),
                                normalized,
                                tokens.hash(response.snapshotToken()),
                                response.snapshot()
                        ))
                        : selection(
                                run.projectId(),
                                run.id(),
                                snapshotToken,
                                normalized
                        ));
    }

    public Mono<TrendResponse> trends(
            UUID projectId,
            String metricKey,
            Instant from,
            Instant to
    ) {
        return trends(projectId, metricKey, null, from, to);
    }

    public Mono<TrendResponse> trends(
            UUID projectId,
            String metricKey,
            String profileReference,
            Instant from,
            Instant to
    ) {
        return trends(
                projectId,
                metricKey,
                profileReference,
                from,
                to,
                null
        );
    }

    public Mono<TrendResponse> trends(
            UUID projectId,
            String metricKey,
            String profileReference,
            Instant from,
            Instant to,
            PushAuditTransportVersionService.ApiVersion apiVersion
    ) {
        registry.require(metricKey);
        String normalizedProfile = profileReference == null
                ? null
                : profileReference.trim();
        if (normalizedProfile != null
                && (normalizedProfile.isEmpty()
                || normalizedProfile.length() > 120)) {
            return Mono.error(new IllegalArgumentException(
                    "profileId must contain 1..120 characters"
            ));
        }
        Instant normalizedTo = Objects.requireNonNull(to, "to")
                .truncatedTo(ChronoUnit.MILLIS);
        Instant normalizedFrom = Objects.requireNonNull(from, "from")
                .truncatedTo(ChronoUnit.MILLIS);
        if (normalizedFrom.isAfter(normalizedTo)
                || Duration.between(normalizedFrom, normalizedTo)
                .compareTo(MAX_TREND_RANGE) > 0) {
            return Mono.error(new IllegalArgumentException(
                    "Trend range must be ordered and at most 90 days"
            ));
        }
        return authorizer.requireProjectAccess(projectId)
                .then(repository.loadTrendSources(
                        projectId,
                        normalizedProfile,
                        normalizedFrom,
                        normalizedTo,
                        apiVersion == null ? null : apiVersion.name()
                ))
                .flatMapMany(Flux::fromIterable)
                .concatMap(source -> snapshot(
                        source,
                        PushEvaluationFilter.unfiltered()
                ).map(snapshot -> {
                    MetricResult metric = metric(
                            snapshot.payload(),
                            metricKey
                    );
                    String compatibility =
                            registry.require(metricKey)
                                    .comparabilityKey();
                    String segment = compatibility.substring(0, 16)
                            + "-"
                            + source.configFingerprint()
                                    .substring(0, 16);
                    return new TrendPoint(
                            source.runId(),
                            source.completedAt(),
                            compatibility,
                            source.configFingerprint(),
                            metric.populationFingerprint(),
                            segment,
                            metric
                    );
                }))
                .collectList()
                .map(points -> new TrendResponse(
                        projectId,
                        metricKey,
                        normalizedFrom,
                        normalizedTo,
                        points
                ))
                .transform(operation -> timedQuery(
                        projectId,
                        "TRENDS",
                        operation
                ));
    }

    public Mono<CompareResponse> compare(
            UUID projectId,
            UUID baselineRunId,
            UUID candidateRunId
    ) {
        if (baselineRunId == null
                || candidateRunId == null
                || baselineRunId.equals(candidateRunId)) {
            return Mono.error(new IllegalArgumentException(
                    "Two distinct run IDs are required"
            ));
        }
        return authorizer.requireProjectAccess(projectId)
                .then(Mono.zip(
                        source(projectId, baselineRunId)
                                .flatMap(value -> snapshot(
                                        value,
                                        PushEvaluationFilter.unfiltered()
                                )),
                        source(projectId, candidateRunId)
                                .flatMap(value -> snapshot(
                                        value,
                                        PushEvaluationFilter.unfiltered()
                                ))
                ))
                .map(pair -> comparison(
                        projectId,
                        pair.getT1(),
                        pair.getT2()
                ))
                .transform(operation -> timedQuery(
                        projectId,
                        "COMPARE",
                        operation
                ));
    }

    private Mono<DashboardResponse> dashboard(
            UUID projectId,
            UUID runId,
            PushEvaluationFilter filter
    ) {
        return source(projectId, runId)
                .flatMap(source -> snapshot(source, filter))
                .flatMap(stored -> source(projectId, runId)
                        .map(current -> response(
                                stored,
                                sameCurrent(
                                        stored.identity(),
                                        current
                                )
                        )))
                .transform(operation -> timedQuery(
                        projectId,
                        "DASHBOARD",
                        operation
                ));
    }

    private Mono<DashboardResponse> anchoredDashboard(
            UUID projectId,
            UUID runId,
            String rawToken,
            PushEvaluationFilter filter
    ) {
        return anchorSource(projectId, runId, rawToken)
                .flatMap(source -> snapshot(source, filter))
                .flatMap(stored -> source(projectId, runId)
                        .map(current -> response(
                                stored,
                                sameCurrent(
                                        stored.identity(),
                                        current
                                )
                        )))
                .transform(operation -> timedQuery(
                        projectId,
                        "DASHBOARD",
                        operation
                ));
    }

    private Mono<StoredSnapshot> snapshot(
            SnapshotSource source,
            PushEvaluationFilter filter
    ) {
        SnapshotIdentity identity = identity(source, filter);
        AtomicReference<DashboardCacheStatus> cache =
                new AtomicReference<>(DashboardCacheStatus.HIT);
        return repository.findByIdentity(identity)
                .switchIfEmpty(Mono.defer(() -> {
                    cache.set(DashboardCacheStatus.MISS);
                    return repository.aggregate(source, filter)
                            .flatMap(aggregate -> repository.databaseTime()
                                    .flatMap(createdAt -> {
                                Instant expiresAt = createdAt.plus(
                                        SNAPSHOT_TTL
                                );
                                String token = tokens.token(
                                        identity,
                                        expiresAt
                                );
                                String tokenHash = tokens.hash(token);
                                List<MetricResult> metricResults =
                                        assembler.assemble(
                                                identity,
                                                aggregate
                                        );
                                DashboardPayload payload =
                                        new DashboardPayload(
                                                source.runId(),
                                                source.decisionVersion(),
                                                source.reviewCutoff(),
                                                source.dataWatermark(),
                                                source.configFingerprint(),
                                                FILTER_SCHEMA_VERSION,
                                                filter.fingerprint(),
                                                filter.asMap(),
                                                METRIC_CATALOG_VERSION,
                                                registry.size(),
                                                aggregate
                                                        .systemBatchVerdict(),
                                                aggregate
                                                        .effectiveBatchVerdict(),
                                                aggregate.totalPopulation(),
                                                aggregate
                                                        .filteredPopulation(),
                                                createdAt,
                                                expiresAt,
                                                true,
                                                metricResults
                                        );
                                return repository.createOrLoad(
                                        new SnapshotDraft(
                                                stableSnapshotId(
                                                        tokenHash
                                                ),
                                                tokenHash,
                                                identity,
                                                identity.etag(),
                                                payload,
                                                createdAt,
                                                expiresAt
                                        )
                                );
                            }));
                }))
                .doOnNext(ignored -> {
                    metrics.recordDashboardCacheEvent(cache.get());
                    observeBestEffort(
                            source.projectId(),
                            PushProjectOperationalObservation.category(
                                    Kind.DASHBOARD_CACHE,
                                    cache.get().name()
                            )
                    );
                });
    }

    private Mono<SnapshotSelection> selection(
            UUID projectId,
            UUID runId,
            String rawToken,
            PushEvaluationFilter filter
    ) {
        return token(projectId, runId, rawToken)
                .flatMap(token -> {
                    SnapshotIdentity identity = token.identity();
                    if (!identity.filterFingerprint().equals(
                            filter.fingerprint()
                    )) {
                        return Mono.error(snapshotMismatch());
                    }
                    if (!token.filter().equals(filter)) {
                        return Mono.error(snapshotMismatch());
                    }
                    return source(projectId, runId)
                            .map(current -> new SnapshotSelection(
                                    projectId,
                                    runId,
                                    identity.decisionVersion(),
                                    identity.reviewCutoff(),
                                    identity.dataWatermark(),
                                    identity.configFingerprint(),
                                    token.filter(),
                                    identity.filterFingerprint(),
                                    token.tokenHash(),
                                    token.filteredPopulation(),
                                    sameCurrent(identity, current)
                            ));
                });
    }

    private Mono<SnapshotSource> anchorSource(
            UUID projectId,
            UUID runId,
            String rawToken
    ) {
        return token(projectId, runId, rawToken)
                .flatMap(token -> source(projectId, runId)
                        .map(current -> {
                            SnapshotIdentity identity = token.identity();
                            return new SnapshotSource(
                                    projectId,
                                    runId,
                                    current.status(),
                                    current.runType(),
                                    identity.decisionVersion(),
                                    current.completedAt(),
                                    identity.reviewCutoff(),
                                    identity.dataWatermark(),
                                    identity.configFingerprint(),
                                    current.systemBatchVerdict(),
                                    current.totalPopulation()
                            );
                        }));
    }

    private Mono<SnapshotTokenRecord> token(
            UUID projectId,
            UUID runId,
            String rawToken
    ) {
        final String tokenHash;
        final Instant embeddedExpiry;
        try {
            tokenHash = tokens.hash(rawToken);
            embeddedExpiry = tokens.embeddedExpiry(rawToken);
        } catch (IllegalArgumentException error) {
            return Mono.error(snapshotMismatch());
        }
        return repository.findToken(tokenHash)
                .switchIfEmpty(Mono.defer(() ->
                        !embeddedExpiry.isAfter(clock.instant())
                                ? Mono.error(snapshotExpired())
                                : Mono.error(snapshotMismatch())))
                .flatMap(token -> {
                    if (token.expired()) {
                        return Mono.error(snapshotExpired());
                    }
                    SnapshotIdentity identity = token.identity();
                    if (!identity.projectId().equals(projectId)
                            || !identity.runId().equals(runId)) {
                        return Mono.error(snapshotMismatch());
                    }
                    return Mono.just(token);
                });
    }

    private SnapshotSelection selection(
            UUID projectId,
            PushEvaluationFilter filter,
            String tokenHash,
            DashboardPayload payload
    ) {
        return new SnapshotSelection(
                projectId,
                payload.runId(),
                payload.runDecisionVersion(),
                payload.reviewCutoff(),
                payload.dataWatermark(),
                payload.configFingerprint(),
                filter,
                payload.filtersFingerprint(),
                tokenHash,
                payload.filteredPopulation(),
                payload.current()
        );
    }

    private DashboardResponse response(
            StoredSnapshot stored,
            boolean current
    ) {
        if (!current) {
            metrics.recordDashboardSnapshotStale(
                    SnapshotStaleReason.DECISION_VERSION_CHANGED
            );
            observeBestEffort(
                    stored.identity().projectId(),
                    PushProjectOperationalObservation.category(
                            Kind.DASHBOARD_STALE,
                            SnapshotStaleReason
                                    .DECISION_VERSION_CHANGED
                                    .name()
                    )
            );
        }
        String token = tokens.token(
                stored.identity(),
                stored.expiresAt()
        );
        if (!tokens.hash(token).equals(stored.tokenHash())) {
            throw new IllegalStateException(
                    "Push dashboard token identity mismatch"
            );
        }
        return new DashboardResponse(
                token,
                stored.etag(),
                stored.payload().withCurrent(current)
        );
    }

    private Mono<SnapshotSource> source(
            UUID projectId,
            UUID runId
    ) {
        return repository.loadSource(projectId, runId)
                .switchIfEmpty(Mono.error(notFound()))
                .flatMap(source -> source.status() == RunStatus.COMPLETED
                        ? Mono.just(source)
                        : Mono.error(new PushQualityFailure(
                                FailureKind.CONFLICT,
                                "PUSH_EVALUATION_NOT_COMPLETED"
                        )));
    }

    private Mono<Run> authorizedRun(UUID runId) {
        if (runId == null) {
            return Mono.error(notFound());
        }
        return runs.findById(runId)
                .switchIfEmpty(Mono.error(notFound()))
                .flatMap(run -> authorizer.requireProjectAccess(
                                run.projectId()
                        )
                        .thenReturn(run))
                .onErrorMap(NotFoundException.class, ignored -> notFound());
    }

    private CompareResponse comparison(
            UUID projectId,
            StoredSnapshot baseline,
            StoredSnapshot candidate
    ) {
        DashboardPayload left = baseline.payload();
        DashboardPayload right = candidate.payload();
        List<String> populationReasons = new ArrayList<>();
        if (left.totalPopulation() != right.totalPopulation()) {
            populationReasons.add("TOTAL_POPULATION_DIFFERS");
        }
        if (!left.configFingerprint().equals(
                right.configFingerprint()
        )) {
            populationReasons.add("CONFIG_FINGERPRINT_DIFFERS");
        }
        List<MetricComparison> comparisons = registry.definitions()
                .stream()
                .map(definition -> {
                    MetricResult leftMetric = metric(
                            left,
                            definition.metricKey()
                    );
                    MetricResult rightMetric = metric(
                            right,
                            definition.metricKey()
                    );
                    List<String> reasons = new ArrayList<>();
                    if (!left.configFingerprint().equals(
                            right.configFingerprint()
                    )) {
                        reasons.add("CONFIG_FINGERPRINT_MISMATCH");
                    }
                    if (!leftMetric.definitionVersion().equals(
                            rightMetric.definitionVersion()
                    )
                            || leftMetric.valueType()
                            != rightMetric.valueType()
                            || leftMetric.grain() != rightMetric.grain()
                            || !leftMetric.unit().equals(
                            rightMetric.unit()
                    )
                            || !Objects.equals(
                            leftMetric.denominatorCode(),
                            rightMetric.denominatorCode()
                    )) {
                        reasons.add("METRIC_DEFINITION_MISMATCH");
                    }
                    String status = reasons.isEmpty()
                            ? "COMPARABLE"
                            : "INCOMPATIBLE";
                    return new MetricComparison(
                            definition.metricKey(),
                            status,
                            reasons,
                            leftMetric,
                            rightMetric,
                            reasons.isEmpty()
                                    ? delta(leftMetric, rightMetric)
                                    : null
                    );
                })
                .toList();
        return new CompareResponse(
                projectId,
                left.runId(),
                right.runId(),
                populationReasons.isEmpty()
                        ? "COMPATIBLE"
                        : "DIFFERENT",
                populationReasons,
                comparisons
        );
    }

    private static BigDecimal delta(
            MetricResult baseline,
            MetricResult candidate
    ) {
        Object left = baseline.payload().get("value");
        Object right = candidate.payload().get("value");
        if (!(left instanceof Number) || !(right instanceof Number)) {
            return null;
        }
        return new BigDecimal(right.toString())
                .subtract(new BigDecimal(left.toString()));
    }

    private static MetricResult metric(
            DashboardPayload payload,
            String key
    ) {
        return payload.metrics().stream()
                .filter(metric -> metric.metricKey().equals(key))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(
                        "Dashboard snapshot is missing metric " + key
                ));
    }

    private static SnapshotIdentity identity(
            SnapshotSource source,
            PushEvaluationFilter filter
    ) {
        return new SnapshotIdentity(
                source.projectId(),
                source.runId(),
                source.decisionVersion(),
                source.reviewCutoff(),
                source.dataWatermark(),
                source.configFingerprint(),
                filter.fingerprint(),
                METRIC_CATALOG_VERSION,
                METRIC_DEFINITION_VERSION
        );
    }

    private static boolean sameCurrent(
            SnapshotIdentity identity,
            SnapshotSource current
    ) {
        return identity.projectId().equals(current.projectId())
                && identity.runId().equals(current.runId())
                && identity.decisionVersion()
                == current.decisionVersion()
                && identity.reviewCutoff().equals(
                current.reviewCutoff()
        )
                && identity.dataWatermark().equals(
                current.dataWatermark()
        )
                && identity.configFingerprint().equals(
                current.configFingerprint()
        );
    }

    private <T> Mono<T> timedQuery(
            UUID projectId,
            String operationCode,
            Mono<T> operation
    ) {
        long started = System.nanoTime();
        return operation.timeout(QUERY_TIMEOUT)
                .doOnSuccess(ignored -> {
                    Duration duration =
                            PushQualityMetricsPort.elapsed(started);
                    metrics.recordDashboardQuery(
                            OperationStatus.SUCCESS
                    );
                    metrics.recordDashboardQueryDuration(
                            OperationStatus.SUCCESS,
                            duration
                    );
                    observeBestEffort(
                            projectId,
                            PushProjectOperationalObservation.dashboardQuery(
                                    operationCode,
                                    OperationStatus.SUCCESS.name(),
                                    duration
                            )
                    );
                })
                .doOnError(error -> {
                    Duration duration =
                            PushQualityMetricsPort.elapsed(started);
                    OperationStatus status =
                            error instanceof TimeoutException
                                    ? OperationStatus.UNAVAILABLE
                                    : OperationStatus.FAILURE;
                    metrics.recordDashboardQuery(
                            status
                    );
                    metrics.recordDashboardQueryDuration(
                            status,
                            duration
                    );
                    observeBestEffort(
                            projectId,
                            PushProjectOperationalObservation.dashboardQuery(
                                    operationCode,
                                    status.name(),
                                    duration
                            )
                    );
                })
                .onErrorMap(
                        TimeoutException.class,
                        ignored -> new PushQualityFailure(
                                FailureKind.SERVICE_UNAVAILABLE,
                                "PUSH_DASHBOARD_QUERY_TIMEOUT"
                        )
                );
    }

    private void observeBestEffort(
            UUID projectId,
            PushProjectOperationalObservation observation
    ) {
        if (backgroundTasks == null) {
            return;
        }
        backgroundTasks.launch(
                "push-quality-operational-observation",
                Mono.defer(() -> observations.record(projectId, observation))
                        .onErrorComplete()
                        .then()
        );
    }

    private static PushQualityFailure snapshotExpired() {
        return new PushQualityFailure(
                FailureKind.GONE,
                "SNAPSHOT_EXPIRED"
        );
    }

    private static PushQualityFailure snapshotMismatch() {
        return new PushQualityFailure(
                FailureKind.CONFLICT,
                "SNAPSHOT_MISMATCH"
        );
    }

    private static NotFoundException notFound() {
        return new NotFoundException("Push evaluation not found");
    }
}
