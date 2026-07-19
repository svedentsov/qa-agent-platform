package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.api.AuditApiDtos;
import com.svedentsov.qa.audit.domain.AuditEventCatalog;
import com.svedentsov.qa.audit.query.AuditAuthorizedScope;
import com.svedentsov.qa.audit.query.AuditCursorCodec;
import com.svedentsov.qa.audit.query.AuditFacetCount;
import com.svedentsov.qa.audit.query.AuditQueryEvent;
import com.svedentsov.qa.audit.query.AuditQueryException;
import com.svedentsov.qa.audit.query.AuditQueryFilter;
import com.svedentsov.qa.audit.query.AuditQueryRepository;
import com.svedentsov.qa.audit.query.AuditRelatedEvent;
import com.svedentsov.qa.audit.security.AuditFieldPolicy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.time.Duration;
import java.time.format.DateTimeParseException;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeoutException;

@Service
@Slf4j
public final class AuditQueryService {

    public static final int DEFAULT_LIMIT = 50;
    public static final int MAX_LIMIT = 100;

    private final Optional<AuditQueryRepository> repository;
    private final AuditCursorCodec cursors;
    private final AuditFieldPolicy fieldPolicy;
    private final AuditSourceHealthService sourceHealth;
    private final Clock clock;
    private final Duration timeout;
    private final AuditQueryMetrics metrics;

    @Autowired
    public AuditQueryService(
            Optional<AuditQueryRepository> repository,
            AuditCursorCodec cursors,
            AuditFieldPolicy fieldPolicy,
            AuditSourceHealthService sourceHealth,
            AuditQueryMetrics metrics,
            @Value("${app.audit.query.timeout:PT5S}") Duration timeout
    ) {
        this(repository, cursors, fieldPolicy, sourceHealth, Clock.systemUTC(), timeout, metrics);
    }

    public AuditQueryService(
            AuditQueryRepository repository,
            AuditCursorCodec cursors,
            AuditFieldPolicy fieldPolicy,
            Clock clock
    ) {
        this(Optional.ofNullable(repository), cursors, fieldPolicy,
                AuditSourceHealthService.withoutOperationalProbe(clock), clock, Duration.ofSeconds(5), null);
    }

    public AuditQueryService(
            AuditQueryRepository repository,
            AuditCursorCodec cursors,
            AuditFieldPolicy fieldPolicy,
            Clock clock,
            Duration timeout
    ) {
        this(Optional.ofNullable(repository), cursors, fieldPolicy,
                AuditSourceHealthService.withoutOperationalProbe(clock), clock, timeout, null);
    }

    AuditQueryService(
            AuditQueryRepository repository,
            AuditCursorCodec cursors,
            AuditFieldPolicy fieldPolicy,
            AuditSourceHealthService sourceHealth,
            Clock clock,
            Duration timeout
    ) {
        this(Optional.ofNullable(repository), cursors, fieldPolicy, sourceHealth, clock, timeout, null);
    }

    private AuditQueryService(
            Optional<AuditQueryRepository> repository,
            AuditCursorCodec cursors,
            AuditFieldPolicy fieldPolicy,
            AuditSourceHealthService sourceHealth,
            Clock clock,
            Duration timeout,
            AuditQueryMetrics metrics
    ) {
        this.repository = repository;
        this.cursors = cursors;
        this.fieldPolicy = fieldPolicy;
        this.sourceHealth = sourceHealth;
        this.clock = clock;
        if (timeout == null || timeout.isZero() || timeout.isNegative()
                || timeout.compareTo(Duration.ofSeconds(30)) > 0) {
            throw new IllegalArgumentException("Audit query timeout must be between 1ms and 30s");
        }
        this.timeout = timeout;
        this.metrics = metrics;
    }

    public Mono<AuditApiDtos.EventPage> list(
            Map<String, ? extends Collection<String>> parameters,
            AuditAuthorizedScope scope
    ) {
        return bounded(Mono.defer(() -> {
            AuditQueryRepository readRepository = repository.orElseThrow(AuditQueryException::unavailable);
            Instant now = clock.instant();
            int limit = limit(parameters);
            String cursor = single(parameters, "cursor");
            String scopeHash = cursors.hash(scope.canonical());
            AuditCursorCodec.CursorPayload decoded = cursor == null
                    ? null
                    : cursors.decodeScopeBound(cursor, scopeHash);
            Instant snapshotAt = decoded == null ? now : decoded.snapshotAt();
            AuditQueryFilter filter = AuditQueryFilter.parse(parameters, snapshotAt);
            String filterHash = cursors.hash(filter.canonical());
            if (decoded != null) {
                cursors.verifyFilterBinding(decoded, filterHash);
            }
            AuditQueryRepository.PageRequest request = new AuditQueryRepository.PageRequest(
                    filter,
                    snapshotAt,
                    decoded == null ? null : decoded.lastOccurredAt(),
                    decoded == null ? null : decoded.lastEventId(),
                    limit + 1
            );
            return readRepository.findPage(request, scope)
                    .flatMap(rows -> sourceHealth.snapshot(readRepository, scope)
                            .map(health -> page(
                                    rows, limit, filter, snapshotAt, filterHash, scopeHash, health
                            )));
        }));
    }

    public Mono<AuditApiDtos.EventDetail> detail(String rawEventId, AuditAuthorizedScope scope) {
        return bounded(Mono.defer(() -> {
            AuditQueryRepository readRepository = repository.orElseThrow(AuditQueryException::unavailable);
            UUID eventId;
            try {
                eventId = UUID.fromString(rawEventId);
            } catch (RuntimeException exception) {
                throw AuditQueryException.invalidFilter();
            }
            return readRepository.findById(eventId, scope)
                    .switchIfEmpty(Mono.error(AuditQueryException.notFound()))
                    .map(event -> AuditApiDtos.detail(event, fieldPolicy));
        }));
    }

    public Mono<AuditApiDtos.RelatedEvents> related(
            String rawEventId,
            String rawLimit,
            AuditAuthorizedScope scope
    ) {
        return bounded(Mono.defer(() -> {
            AuditQueryRepository readRepository = repository.orElseThrow(AuditQueryException::unavailable);
            UUID anchorEventId = eventId(rawEventId);
            int limit = boundedLimit(rawLimit, 100);
            return readRepository.findById(anchorEventId, scope)
                    .switchIfEmpty(Mono.error(AuditQueryException.notFound()))
                    .then(Mono.defer(() -> readRepository.findRelated(anchorEventId, limit, scope)))
                    .map(rows -> new AuditApiDtos.RelatedEvents(rows.stream()
                            .map(row -> new AuditApiDtos.RelatedEvent(
                                    AuditApiDtos.listItem(row.event()), row.relation().name()))
                            .toList()));
        }));
    }

    public Mono<AuditApiDtos.Facets> facets(
            Map<String, ? extends Collection<String>> parameters,
            AuditAuthorizedScope scope
    ) {
        return bounded(Mono.defer(() -> {
            AuditQueryFilter filter = aggregateFilter(parameters, clock.instant());
            return repository.orElseThrow(AuditQueryException::unavailable)
                    .facets(filter, scope)
                    .map(counts -> new AuditApiDtos.Facets(
                            facet(counts, "category"), facet(counts, "eventType"),
                            facet(counts, "outcome"), facet(counts, "severity"),
                            AuditApiDtos.applied(filter)
                    ));
        }));
    }

    public Mono<AuditApiDtos.Summary> summary(
            Map<String, ? extends Collection<String>> parameters,
            AuditAuthorizedScope scope
    ) {
        return bounded(Mono.defer(() -> {
            AuditQueryFilter filter = aggregateFilter(parameters, clock.instant());
            return repository.orElseThrow(AuditQueryException::unavailable)
                    .summary(filter, scope)
                    .map(summary -> new AuditApiDtos.Summary(
                            summary.total(), summary.denied(), summary.failures(), summary.critical(),
                            summary.agentTerminalFailures(), summary.sourceLagSeconds(),
                            AuditApiDtos.applied(filter)
                    ));
        }));
    }

    public Mono<AuditApiDtos.NewEventsProbe> newEvents(
            Map<String, ? extends Collection<String>> parameters,
            AuditAuthorizedScope scope
    ) {
        return bounded(Mono.defer(() -> {
            Instant checkedAt = clock.instant();
            LinkedHashMap<String, Collection<String>> filterParameters = copy(parameters);
            String rawSnapshot = single(filterParameters, "sinceSnapshot");
            filterParameters.remove("sinceSnapshot");
            rejectPagination(filterParameters);
            Instant sinceSnapshot = strictInstant(rawSnapshot);
            if (sinceSnapshot.isAfter(checkedAt)
                    || sinceSnapshot.isBefore(checkedAt.minus(Duration.ofDays(31)))) {
                throw AuditQueryException.invalidFilter();
            }
            AuditQueryFilter filter = AuditQueryFilter.parse(filterParameters, checkedAt);
            return repository.orElseThrow(AuditQueryException::unavailable)
                    .newestRecordedAfter(filter, sinceSnapshot, checkedAt, scope)
                    .map(newest -> new AuditApiDtos.NewEventsProbe(true, newest, checkedAt))
                    .defaultIfEmpty(new AuditApiDtos.NewEventsProbe(false, null, checkedAt));
        }));
    }

    public List<AuditApiDtos.EventType> eventTypes() {
        return AuditEventCatalog.definitions().stream()
                .map(AuditApiDtos::eventType)
                .sorted(java.util.Comparator.comparing(AuditApiDtos.EventType::eventType))
                .toList();
    }

    private AuditApiDtos.EventPage page(
            List<AuditQueryEvent> rows,
            int limit,
            AuditQueryFilter filter,
            Instant snapshotAt,
            String filterHash,
            String scopeHash,
            List<AuditApiDtos.SourceHealth> sourceHealth
    ) {
        boolean hasMore = rows.size() > limit;
        List<AuditQueryEvent> selected = hasMore ? rows.subList(0, limit) : rows;
        String nextCursor = null;
        if (hasMore && !selected.isEmpty()) {
            AuditQueryEvent last = selected.getLast();
            nextCursor = cursors.encode(snapshotAt, last.occurredAt(), last.eventId(), filterHash, scopeHash);
        }
        return new AuditApiDtos.EventPage(
                selected.stream().map(AuditApiDtos::listItem).toList(),
                nextCursor,
                hasMore,
                snapshotAt,
                sourceHealth,
                AuditApiDtos.applied(filter)
        );
    }

    private int limit(Map<String, ? extends Collection<String>> parameters) {
        String raw = single(parameters, "limit");
        if (raw == null) {
            return DEFAULT_LIMIT;
        }
        try {
            int parsed = Integer.parseInt(raw);
            if (parsed < 1 || parsed > MAX_LIMIT) {
                throw AuditQueryException.invalidFilter();
            }
            return parsed;
        } catch (NumberFormatException exception) {
            throw AuditQueryException.invalidFilter();
        }
    }

    private int boundedLimit(String raw, int max) {
        if (raw == null) {
            return max;
        }
        try {
            int value = Integer.parseInt(raw);
            if (value < 1 || value > max) {
                throw AuditQueryException.invalidFilter();
            }
            return value;
        } catch (NumberFormatException exception) {
            throw AuditQueryException.invalidFilter();
        }
    }

    private AuditQueryFilter aggregateFilter(
            Map<String, ? extends Collection<String>> parameters,
            Instant now
    ) {
        rejectPagination(parameters);
        return AuditQueryFilter.parse(parameters, now);
    }

    private void rejectPagination(Map<String, ? extends Collection<String>> parameters) {
        if (parameters.containsKey("cursor") || parameters.containsKey("limit")) {
            throw AuditQueryException.invalidFilter();
        }
    }

    private List<AuditApiDtos.FacetValue> facet(List<AuditFacetCount> counts, String dimension) {
        return counts.stream()
                .filter(count -> dimension.equals(count.dimension()))
                .map(count -> new AuditApiDtos.FacetValue(count.value(), count.count()))
                .toList();
    }

    private UUID eventId(String raw) {
        try {
            return UUID.fromString(raw);
        } catch (RuntimeException exception) {
            throw AuditQueryException.invalidFilter();
        }
    }

    private Instant strictInstant(String raw) {
        if (raw == null || !raw.endsWith("Z")) {
            throw AuditQueryException.invalidFilter();
        }
        try {
            return Instant.parse(raw);
        } catch (DateTimeParseException exception) {
            throw AuditQueryException.invalidFilter();
        }
    }

    private LinkedHashMap<String, Collection<String>> copy(
            Map<String, ? extends Collection<String>> source
    ) {
        LinkedHashMap<String, Collection<String>> copy = new LinkedHashMap<>();
        source.forEach((key, value) -> copy.put(key, value));
        return copy;
    }

    private <T> Mono<T> bounded(Mono<T> source) {
        Mono<T> bounded = source
                .timeout(timeout, Mono.error(new TimeoutException("Audit query timed out")))
                .doOnError(error -> {
                    if (!(error instanceof AuditQueryException queryError)
                            || "AUDIT_SOURCE_INCOMPLETE".equals(queryError.code())) {
                        log.error("Audit query failed before public error mapping: type={}",
                                error.getClass().getName(), error);
                    }
                })
                .onErrorMap(error -> !(error instanceof AuditQueryException),
                        error -> AuditQueryException.unavailable());
        return metrics == null ? bounded : metrics.record(bounded);
    }

    private String single(Map<String, ? extends Collection<String>> parameters, String name) {
        Collection<String> values = parameters.get(name);
        if (values == null || values.isEmpty()) {
            return null;
        }
        if (values.size() != 1) {
            throw AuditQueryException.invalidFilter();
        }
        String value = values.iterator().next();
        if (value == null || value.isBlank()) {
            throw AuditQueryException.invalidFilter();
        }
        return value.trim();
    }
}
