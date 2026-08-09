package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.api.AuditApiDtos;
import com.svedentsov.qa.audit.infrastructure.AuditOutboxHealthSnapshot;
import com.svedentsov.qa.audit.infrastructure.AuditOutboxRepository;
import com.svedentsov.qa.audit.query.AuditAuthorizedScope;
import com.svedentsov.qa.audit.query.AuditQueryEvent;
import com.svedentsov.qa.audit.query.AuditQueryRepository;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AuditSourceHealthServiceTest {

    private static final Instant NOW = Instant.parse("2026-07-16T10:00:00Z");
    private static final AuditAuthorizedScope SCOPE = AuditAuthorizedScope.instanceAdmin(
            "admin-id", List.of("ROLE_ADMIN", "AUDIT_VIEW")
    );

    @Test
    void reportsActualCanonicalLagDegradedOutboxAndExecutableProducerCoverage() {
        AuditOutboxRepository outbox = mock(AuditOutboxRepository.class);
        AuditRuntimeCompletenessService runtime = mock(AuditRuntimeCompletenessService.class);
        when(outbox.healthSnapshot()).thenReturn(Mono.just(
                new AuditOutboxHealthSnapshot(3, 0, 1, 45)
        ));
        when(runtime.snapshot()).thenReturn(Mono.just(runtimeSnapshot(false)));
        AuditSourceHealthService service = new AuditSourceHealthService(
                Optional.of(outbox), true, Optional.of(runtime), Clock.fixed(NOW, ZoneOffset.UTC)
        );

        List<AuditApiDtos.SourceHealth> result = service.snapshot(
                repository(Mono.just(NOW.minusSeconds(7))), SCOPE
        ).block();

        assertThat(result).containsExactly(
                new AuditApiDtos.SourceHealth("canonical-audit-store", "CURRENT", 7),
                new AuditApiDtos.SourceHealth("audit-outbox-projector", "DEGRADED", 45),
                new AuditApiDtos.SourceHealth("producer-contract-coverage", "CURRENT", 0),
                new AuditApiDtos.SourceHealth("producer-runtime:iam", "CURRENT", 0),
                new AuditApiDtos.SourceHealth("producer-runtime:scheduler", "UNKNOWN", 0),
                new AuditApiDtos.SourceHealth("producer-runtime:retention", "UNKNOWN", 0),
                new AuditApiDtos.SourceHealth("producer-runtime:export", "UNKNOWN", 0),
                new AuditApiDtos.SourceHealth("producer-runtime:agent", "UNKNOWN", 0),
                new AuditApiDtos.SourceHealth("producer-runtime:assistant", "UNKNOWN", 0),
                new AuditApiDtos.SourceHealth("producer-runtime:authentication", "UNKNOWN", 0),
                new AuditApiDtos.SourceHealth("producer-runtime:authorization", "UNKNOWN", 0),
                new AuditApiDtos.SourceHealth("producer-runtime:settings", "UNKNOWN", 0),
                new AuditApiDtos.SourceHealth("producer-runtime:integration", "UNKNOWN", 0),
                new AuditApiDtos.SourceHealth("producer-runtime:sensitive-view", "UNKNOWN", 0),
                new AuditApiDtos.SourceHealth("producer-runtime:pushquality", "UNKNOWN", 0),
                new AuditApiDtos.SourceHealth("producer-runtime-instrumented", "CURRENT", 0),
                new AuditApiDtos.SourceHealth("producer-runtime-completeness", "CURRENT", 0)
        );
    }

    @Test
    void mapsUnavailableOperationalProbesToExplicitUnknown() {
        AuditOutboxRepository outbox = mock(AuditOutboxRepository.class);
        when(outbox.healthSnapshot()).thenReturn(Mono.error(new IllegalStateException("database unavailable")));
        AuditSourceHealthService service = new AuditSourceHealthService(
                Optional.of(outbox), true, Clock.fixed(NOW, ZoneOffset.UTC)
        );

        List<AuditApiDtos.SourceHealth> result = service.snapshot(
                repository(Mono.error(new IllegalStateException("query role unavailable"))), SCOPE
        ).block();

        assertThat(result).hasSize(17);
        assertThat(result).filteredOn(item -> "producer-contract-coverage".equals(item.source()))
                .extracting(AuditApiDtos.SourceHealth::status)
                .containsExactly("CURRENT");
        assertThat(result).filteredOn(item -> !"producer-contract-coverage".equals(item.source()))
                .extracting(AuditApiDtos.SourceHealth::status)
                .containsOnly("UNKNOWN");
    }

    @Test
    void measuredViolationDegradesBothInstrumentedAndGlobalSignals() {
        AuditRuntimeCompletenessService runtime = mock(AuditRuntimeCompletenessService.class);
        when(runtime.snapshot()).thenReturn(Mono.just(runtimeSnapshot(true)));
        AuditSourceHealthService service = new AuditSourceHealthService(
                Optional.empty(), false, Optional.of(runtime), Clock.fixed(NOW, ZoneOffset.UTC)
        );

        List<AuditApiDtos.SourceHealth> result = service.snapshot(
                repository(Mono.empty()), SCOPE
        ).block();

        assertThat(result).contains(
                new AuditApiDtos.SourceHealth("producer-runtime:iam", "DEGRADED", 90),
                new AuditApiDtos.SourceHealth("producer-runtime-instrumented", "DEGRADED", 90),
                new AuditApiDtos.SourceHealth("producer-runtime-completeness", "DEGRADED", 90)
        );
    }

    @Test
    void availableProbeWithNoMatureExpectationsRemainsUnknownInsteadOfClaimingPartial() {
        AuditRuntimeCompletenessService runtime = mock(AuditRuntimeCompletenessService.class);
        when(runtime.snapshot()).thenReturn(Mono.just(emptyRuntimeSnapshot()));
        AuditSourceHealthService service = new AuditSourceHealthService(
                Optional.empty(), false, Optional.of(runtime), Clock.fixed(NOW, ZoneOffset.UTC)
        );

        List<AuditApiDtos.SourceHealth> result = service.snapshot(
                repository(Mono.empty()), SCOPE
        ).block();

        assertThat(result).contains(
                new AuditApiDtos.SourceHealth("producer-runtime:iam", "UNKNOWN", 0),
                new AuditApiDtos.SourceHealth("producer-runtime-instrumented", "UNKNOWN", 0),
                new AuditApiDtos.SourceHealth("producer-runtime-completeness", "UNKNOWN", 0)
        );
    }

    private AuditRuntimeCompletenessSnapshot runtimeSnapshot(boolean missing) {
        LinkedHashMap<String, AuditRuntimeProducerCompleteness> producers = new LinkedHashMap<>();
        AuditRuntimeExpectationCoverageRegistry.producers().keySet().forEach(producerId ->
                producers.put(producerId, AuditRuntimeProducerCompleteness.empty(producerId))
        );
        producers.put(
                "iam-transactional-producer",
                missing
                        ? new AuditRuntimeProducerCompleteness(
                                "iam-transactional-producer", 1, 0, 1, 0, 0, 0, 0, 90
                        )
                        : new AuditRuntimeProducerCompleteness(
                                "iam-transactional-producer", 1, 1, 0, 0, 0, 0, 0, 0
                        )
        );
        return new AuditRuntimeCompletenessSnapshot(
                NOW.minusSeconds(3600), NOW.minusSeconds(120), NOW, true,
                AuditRuntimeExpectationCoverageRegistry.instrumentedEventTypes().size(),
                AuditRuntimeExpectationCoverageRegistry.catalogEventTypeCount(),
                Map.copyOf(producers)
        );
    }

    private AuditRuntimeCompletenessSnapshot emptyRuntimeSnapshot() {
        LinkedHashMap<String, AuditRuntimeProducerCompleteness> producers = new LinkedHashMap<>();
        AuditRuntimeExpectationCoverageRegistry.producers().keySet().forEach(producerId ->
                producers.put(producerId, AuditRuntimeProducerCompleteness.empty(producerId))
        );
        return new AuditRuntimeCompletenessSnapshot(
                NOW.minusSeconds(3600), NOW.minusSeconds(120), NOW, true,
                AuditRuntimeExpectationCoverageRegistry.instrumentedEventTypes().size(),
                AuditRuntimeExpectationCoverageRegistry.catalogEventTypeCount(),
                producers
        );
    }

    private AuditQueryRepository repository(Mono<Instant> latest) {
        return new AuditQueryRepository() {
            @Override
            public Mono<List<AuditQueryEvent>> findPage(PageRequest request, AuditAuthorizedScope scope) {
                return Mono.just(List.of());
            }

            @Override
            public Mono<AuditQueryEvent> findById(UUID eventId, AuditAuthorizedScope scope) {
                return Mono.empty();
            }

            @Override
            public Mono<Instant> latestRecordedAt(AuditAuthorizedScope scope) {
                return latest;
            }
        };
    }
}
