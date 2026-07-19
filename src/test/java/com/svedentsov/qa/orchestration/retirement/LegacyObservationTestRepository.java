package com.svedentsov.qa.orchestration.retirement;

import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static com.svedentsov.qa.orchestration.retirement.LegacyRetirementContracts.*;

final class LegacyObservationTestRepository implements LegacyRetirementEvidenceRepository {

    final List<TrafficObservation> traffic = new CopyOnWriteArrayList<>();
    final List<CoverageInterval> coverage = new CopyOnWriteArrayList<>();
    volatile boolean failTraffic;
    volatile boolean failCoverage;

    @Override
    public Mono<RegistrySnapshot> appendRegistry(RegistrySnapshot registry) {
        return Mono.just(registry);
    }

    @Override
    public Mono<TrafficReceipt> appendTraffic(TrafficObservation observation) {
        if (failTraffic) {
            return Mono.error(new IllegalStateException("traffic storage unavailable"));
        }
        traffic.add(observation);
        return Mono.just(new TrafficReceipt(observation.eventId(), true));
    }

    @Override
    public Mono<CoverageReceipt> appendCoverage(CoverageInterval interval) {
        if (failCoverage) {
            return Mono.error(new IllegalStateException("coverage storage unavailable"));
        }
        coverage.add(interval);
        return Mono.just(new CoverageReceipt(interval.intervalId(), true));
    }

    @Override
    public Mono<ConsumerInventorySnapshot> appendConsumerInventory(
        ConsumerInventorySnapshot inventory
    ) {
        return Mono.just(inventory);
    }

    @Override
    public Mono<ConsumerInventorySnapshot> findLatestConsumerInventory(String registryHash) {
        return Mono.empty();
    }

    @Override
    public Mono<ClosureEvidence> appendClosureEvidence(ClosureEvidence evidence) {
        return Mono.just(evidence);
    }

    @Override
    public Mono<ClosureEvidence> findLatestClosureEvidence(String registryHash) {
        return Mono.empty();
    }

    @Override
    public Mono<TrafficWindowSnapshot> readTrafficWindow(
        String registryHash,
        String entrypointId,
        Instant windowStart,
        Instant windowEnd
    ) {
        return Mono.empty();
    }

    @Override
    public Mono<RetirementAssessment> appendAssessment(RetirementAssessment assessment) {
        return Mono.just(assessment);
    }
}
