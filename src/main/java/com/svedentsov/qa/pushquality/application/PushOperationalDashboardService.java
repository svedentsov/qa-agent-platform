package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushOperationalMetricCatalog;
import com.svedentsov.qa.pushquality.domain
        .PushOperationalDashboardContracts.GroupKey;
import com.svedentsov.qa.pushquality.domain
        .PushOperationalDashboardContracts.MetricStatus;
import com.svedentsov.qa.pushquality.domain
        .PushOperationalDashboardContracts.OperationalDashboardResponse;
import com.svedentsov.qa.pushquality.domain
        .PushOperationalDashboardContracts.OperationalGroup;
import com.svedentsov.qa.pushquality.domain
        .PushOperationalDashboardContracts.OperationalObservation;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain
        .PushOperationalDashboardContracts.MAX_OBSERVATIONS;
import static com.svedentsov.qa.pushquality.domain
        .PushOperationalDashboardContracts.READ_MODEL_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushOperationalDashboardContracts.ROLLUP_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushOperationalDashboardContracts.SCHEMA_VERSION;

/**
 * Authorizes and assembles one bounded project operational rollup.
 */
@Service
public final class PushOperationalDashboardService {

    public static final Duration DEFAULT_WINDOW = Duration.ofDays(30);
    public static final Duration MAX_WINDOW = Duration.ofDays(90);
    private static final Duration QUERY_TIMEOUT = Duration.ofSeconds(5);

    private final PushProjectScopeAuthorizer authorizer;
    private final PushOperationalDashboardPort repository;
    private final Clock clock;

    public PushOperationalDashboardService(
            PushProjectScopeAuthorizer authorizer,
            PushOperationalDashboardPort repository,
            Clock clock
    ) {
        this.authorizer = Objects.requireNonNull(
                authorizer,
                "authorizer"
        );
        this.repository = Objects.requireNonNull(
                repository,
                "repository"
        );
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<OperationalDashboardResponse> dashboard(
            UUID projectId,
            Instant requestedFrom,
            Instant requestedTo
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Instant fallbackTo = clock.instant()
                .truncatedTo(ChronoUnit.MILLIS);
        Instant to = (requestedTo == null ? fallbackTo : requestedTo)
                .truncatedTo(ChronoUnit.MILLIS);
        Instant from = (requestedFrom == null
                ? to.minus(DEFAULT_WINDOW)
                : requestedFrom).truncatedTo(ChronoUnit.MILLIS);
        Duration window = Duration.between(from, to);
        if (window.isZero()
                || window.isNegative()
                || window.compareTo(MAX_WINDOW) > 0
                || from.isAfter(fallbackTo)
                || to.isAfter(fallbackTo.plus(Duration.ofMinutes(1)))) {
            return Mono.error(new IllegalArgumentException(
                    "Operational window must be ordered, not future "
                            + "and at most 90 days"
            ));
        }
        return authorizer.requireProjectAccess(projectId)
                .then(repository.load(projectId, from, to))
                .map(snapshot -> response(
                        projectId,
                        from,
                        to,
                        snapshot.readModelVersion(),
                        snapshot.asOf(),
                        snapshot.observations()
                ))
                .timeout(QUERY_TIMEOUT);
    }

    private static OperationalDashboardResponse response(
            UUID projectId,
            Instant from,
            Instant to,
            String readModelVersion,
            Instant asOf,
            List<OperationalObservation> observations
    ) {
        if (!READ_MODEL_VERSION.equals(readModelVersion)) {
            throw new IllegalStateException(
                    "Operational dashboard read model is unsupported"
            );
        }
        List<OperationalObservation> safe = List.copyOf(
                observations == null ? List.of() : observations
        );
        if (safe.size() > MAX_OBSERVATIONS) {
            throw new IllegalStateException(
                    "Operational rollup exceeded bounded observation count"
            );
        }
        Map<GroupKey, List<OperationalObservation>> byGroup =
                new EnumMap<>(GroupKey.class);
        for (GroupKey key : GroupKey.values()) {
            byGroup.put(key, new ArrayList<>());
        }
        safe.forEach(observation ->
                byGroup.get(observation.groupKey()).add(observation));
        Comparator<OperationalObservation> order = Comparator
                .comparing(OperationalObservation::metricKey)
                .thenComparing(
                        OperationalObservation::bucketStart,
                        Comparator.nullsFirst(Comparator.naturalOrder())
                )
                .thenComparing(
                        OperationalObservation::category,
                        Comparator.nullsFirst(String::compareTo)
                );
        List<OperationalGroup> groups = new ArrayList<>();
        for (GroupKey key : GroupKey.values()) {
            List<OperationalObservation> values = byGroup.get(key)
                    .stream()
                    .sorted(order)
                    .toList();
            groups.add(new OperationalGroup(
                    key,
                    key.label(),
                    groupStatus(values),
                    values
            ));
        }
        return new OperationalDashboardResponse(
                SCHEMA_VERSION,
                PushOperationalMetricCatalog.VERSION,
                ROLLUP_VERSION,
                readModelVersion,
                projectId,
                from,
                to,
                asOf,
                asOf,
                GroupKey.values().length,
                groups.size(),
                groups
        );
    }

    private static MetricStatus groupStatus(
            List<OperationalObservation> observations
    ) {
        if (observations.isEmpty()) {
            return MetricStatus.EMPTY;
        }
        boolean available = observations.stream().anyMatch(observation ->
                observation.status() == MetricStatus.AVAILABLE);
        boolean unavailable = observations.stream().anyMatch(observation ->
                observation.status() == MetricStatus.NOT_AVAILABLE
                        || observation.status() == MetricStatus.PARTIAL);
        if (available && unavailable) {
            return MetricStatus.PARTIAL;
        }
        if (available) {
            return MetricStatus.AVAILABLE;
        }
        if (unavailable) {
            return MetricStatus.NOT_AVAILABLE;
        }
        return MetricStatus.EMPTY;
    }
}
