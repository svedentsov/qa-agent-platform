package com.svedentsov.qa.orchestration.retirement;

import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LegacyHttpTrafficObservationFilterTest {

    private static final Instant NOW = Instant.parse("2026-07-12T09:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    @Test
    void exactLegacyHttpRequestWritesReceiptBeforeControllerChain() {
        LegacyObservationTestRepository repository = new LegacyObservationTestRepository();
        LegacyTrafficRecorder recorder = new LegacyTrafficRecorder(
            LegacyEntrypointRegistry.current(), repository, new LegacyRetirementHashing());
        LegacyProbeHealthTracker health = new LegacyProbeHealthTracker(CLOCK);
        LegacyHttpTrafficObservationFilter filter = new LegacyHttpTrafficObservationFilter(
            LegacyRuntimeProbeCatalog.current(), recorder, health, CLOCK);
        AtomicInteger chainCalls = new AtomicInteger();
        MockServerWebExchange exchange = MockServerWebExchange.from(
            MockServerHttpRequest.post("/api/v1/orchestrator/ask-stream")
                .header("X-Assistant-Event-Version", "legacy")
                .build());

        filter.filter(exchange, ignored -> Mono.fromRunnable(chainCalls::incrementAndGet)).block();

        assertEquals(1, chainCalls.get());
        assertEquals(1, repository.traffic.size());
        LegacyRetirementContracts.TrafficObservation observation = repository.traffic.getFirst();
        LegacyRuntimeProbeCatalog.ProbeBinding binding = LegacyRuntimeProbeCatalog.current()
            .requireBinding("legacy.http.universal.stream");
        assertEquals(binding.entrypointId(), observation.entrypointId());
        assertEquals(binding.probeId(), observation.probeId());
        assertEquals(NOW, observation.occurredAt());
    }

    @Test
    void currentStreamTransportDoesNotCreateLegacyTraffic() {
        LegacyObservationTestRepository repository = new LegacyObservationTestRepository();
        LegacyTrafficRecorder recorder = new LegacyTrafficRecorder(
            LegacyEntrypointRegistry.current(), repository, new LegacyRetirementHashing());
        LegacyProbeHealthTracker health = new LegacyProbeHealthTracker(CLOCK);
        LegacyHttpTrafficObservationFilter filter = new LegacyHttpTrafficObservationFilter(
            LegacyRuntimeProbeCatalog.current(), recorder, health, CLOCK);
        AtomicInteger chainCalls = new AtomicInteger();
        MockServerWebExchange exchange = MockServerWebExchange.from(
            MockServerHttpRequest.post("/api/v1/orchestrator/ask-stream")
                .header("X-Assistant-Event-Version", "1")
                .build());

        filter.filter(exchange, ignored -> Mono.fromRunnable(chainCalls::incrementAndGet)).block();

        assertEquals(1, chainCalls.get());
        assertEquals(0, repository.traffic.size());
    }

    @Test
    void trafficWriteFailureKeepsBusinessAliveAndMarksProbeUnhealthy() {
        LegacyObservationTestRepository repository = new LegacyObservationTestRepository();
        repository.failTraffic = true;
        LegacyTrafficRecorder recorder = new LegacyTrafficRecorder(
            LegacyEntrypointRegistry.current(), repository, new LegacyRetirementHashing());
        LegacyProbeHealthTracker health = new LegacyProbeHealthTracker(CLOCK);
        LegacyHttpTrafficObservationFilter filter = new LegacyHttpTrafficObservationFilter(
            LegacyRuntimeProbeCatalog.current(), recorder, health, CLOCK);
        AtomicInteger chainCalls = new AtomicInteger();
        MockServerWebExchange exchange = MockServerWebExchange.from(
            MockServerHttpRequest.post("/api/v1/orchestrator/ask").build());
        LegacyRuntimeProbeCatalog.ProbeBinding binding = LegacyRuntimeProbeCatalog.current()
            .requireBinding("legacy.http.universal.ask");

        filter.filter(
            exchange,
            ignored -> Mono.fromRunnable(chainCalls::incrementAndGet)).block();

        assertEquals(1, chainCalls.get());
        assertEquals(1, health.snapshot(binding).failureCount());
    }
}
