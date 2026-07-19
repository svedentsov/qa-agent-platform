package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.api.AuditApiDtos;
import com.svedentsov.qa.audit.infrastructure.AuditOutboxHealthSnapshot;
import com.svedentsov.qa.audit.infrastructure.AuditOutboxRepository;
import com.svedentsov.qa.audit.query.AuditAuthorizedScope;
import com.svedentsov.qa.audit.query.AuditQueryRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Produces a bounded, non-authoritative health banner for Audit queries.
 * Probe failures are represented explicitly and never turn into a false CURRENT state.
 */
@Service
public final class AuditSourceHealthService {

    static final String CURRENT = "CURRENT";
    static final String PARTIAL = "PARTIAL";
    static final String DEGRADED = "DEGRADED";
    static final String UNKNOWN = "UNKNOWN";

    private final Optional<AuditOutboxRepository> outboxRepository;
    private final boolean outboxProjectorConfigured;
    private final Optional<AuditRuntimeCompletenessService> runtimeCompleteness;
    private final Clock clock;

    @Autowired
    public AuditSourceHealthService(
            Optional<AuditOutboxRepository> outboxRepository,
            Optional<AuditOutboxProjectionScheduler> outboxProjector,
            Optional<AuditRuntimeCompletenessService> runtimeCompleteness
    ) {
        this(outboxRepository, outboxProjector.isPresent(), runtimeCompleteness, Clock.systemUTC());
    }

    AuditSourceHealthService(
            Optional<AuditOutboxRepository> outboxRepository,
            boolean outboxProjectorConfigured,
            Clock clock
    ) {
        this(outboxRepository, outboxProjectorConfigured, Optional.empty(), clock);
    }

    AuditSourceHealthService(
            Optional<AuditOutboxRepository> outboxRepository,
            boolean outboxProjectorConfigured,
            Optional<AuditRuntimeCompletenessService> runtimeCompleteness,
            Clock clock
    ) {
        this.outboxRepository = outboxRepository;
        this.outboxProjectorConfigured = outboxProjectorConfigured;
        this.runtimeCompleteness = runtimeCompleteness;
        this.clock = clock;
    }

    static AuditSourceHealthService withoutOperationalProbe(Clock clock) {
        return new AuditSourceHealthService(Optional.empty(), false, clock);
    }

    public Mono<List<AuditApiDtos.SourceHealth>> snapshot(
            AuditQueryRepository repository,
            AuditAuthorizedScope scope
    ) {
        Instant checkedAt = clock.instant();
        Mono<AuditApiDtos.SourceHealth> canonical = repository.latestRecordedAt(scope)
                .map(recordedAt -> health(
                        "canonical-audit-store",
                        CURRENT,
                        ageSeconds(recordedAt, checkedAt)
                ))
                .switchIfEmpty(Mono.just(health("canonical-audit-store", CURRENT, 0)))
                .onErrorReturn(health("canonical-audit-store", UNKNOWN, 0));

        Mono<AuditApiDtos.SourceHealth> outbox = outboxRepository
                .map(AuditOutboxRepository::healthSnapshot)
                .orElseGet(Mono::empty)
                .map(this::outboxHealth)
                .switchIfEmpty(Mono.just(health("audit-outbox-projector", UNKNOWN, 0)))
                .onErrorReturn(health("audit-outbox-projector", UNKNOWN, 0));

        Mono<List<AuditApiDtos.SourceHealth>> runtime = runtimeCompleteness
                .map(service -> service.snapshot()
                        .map(this::runtimeHealth)
                        .onErrorReturn(runtimeUnknownHealth()))
                .orElseGet(() -> Mono.just(runtimeUnknownHealth()));

        return Mono.zip(canonical, outbox, runtime)
                .map(tuple -> {
                    List<AuditApiDtos.SourceHealth> result = new ArrayList<>();
                    result.add(tuple.getT1());
                    result.add(tuple.getT2());
                    result.add(producerContractCoverage());
                    result.addAll(tuple.getT3());
                    return List.copyOf(result);
                });
    }

    private AuditApiDtos.SourceHealth producerContractCoverage() {
        return health(
                "producer-contract-coverage",
                AuditProducerCoverageRegistry.complete() ? CURRENT : DEGRADED,
                0
        );
    }

    private List<AuditApiDtos.SourceHealth> runtimeHealth(
            AuditRuntimeCompletenessSnapshot snapshot
    ) {
        if (snapshot == null || !snapshot.probeAvailable()) {
            return runtimeUnknownHealth();
        }
        List<AuditApiDtos.SourceHealth> result = new ArrayList<>();
        AuditRuntimeExpectationCoverageRegistry.producers().forEach((producerId, definition) -> {
            AuditRuntimeProducerCompleteness value = snapshot.producers().get(producerId);
            result.add(health(
                    definition.healthSource(),
                    value.hasViolation()
                            ? DEGRADED
                            : value.expectedEvents() > 0 ? CURRENT : UNKNOWN,
                    value.oldestViolationAgeSeconds()
            ));
        });
        result.add(health(
                "producer-runtime-instrumented",
                snapshot.hasMeasuredViolation()
                        ? DEGRADED
                        : snapshot.expectedEvents() > 0
                                ? snapshot.breadthComplete() ? CURRENT : PARTIAL
                                : UNKNOWN,
                snapshot.oldestViolationAgeSeconds()
        ));
        result.add(health(
                "producer-runtime-completeness",
                snapshot.hasMeasuredViolation()
                        ? DEGRADED
                        : snapshot.breadthComplete() && snapshot.expectedEvents() > 0
                                ? CURRENT
                                : UNKNOWN,
                snapshot.oldestViolationAgeSeconds()
        ));
        return List.copyOf(result);
    }

    private List<AuditApiDtos.SourceHealth> runtimeUnknownHealth() {
        List<AuditApiDtos.SourceHealth> result = new ArrayList<>();
        AuditRuntimeExpectationCoverageRegistry.producers().values().forEach(definition ->
                result.add(health(definition.healthSource(), UNKNOWN, 0))
        );
        result.add(health("producer-runtime-instrumented", UNKNOWN, 0));
        result.add(health("producer-runtime-completeness", UNKNOWN, 0));
        return List.copyOf(result);
    }

    private AuditApiDtos.SourceHealth outboxHealth(AuditOutboxHealthSnapshot snapshot) {
        boolean hasBacklog = snapshot.claimable() > 0 || snapshot.quarantined() > 0;
        String status = hasBacklog
                ? DEGRADED
                : outboxProjectorConfigured ? CURRENT : UNKNOWN;
        return health("audit-outbox-projector", status, snapshot.oldestClaimableAgeSeconds());
    }

    private static long ageSeconds(Instant recordedAt, Instant checkedAt) {
        return Math.max(0L, Duration.between(recordedAt, checkedAt).getSeconds());
    }

    private static AuditApiDtos.SourceHealth health(String source, String status, long lagSeconds) {
        return new AuditApiDtos.SourceHealth(source, status, Math.max(0L, lagSeconds));
    }
}
