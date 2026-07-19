package com.svedentsov.qa.orchestration.retirement;

import reactor.core.publisher.Mono;

import java.time.Instant;

import static com.svedentsov.qa.orchestration.retirement.LegacyRetirementContracts.*;

/** Append-only storage boundary for registry, traffic, scan and closure evidence. */
public interface LegacyRetirementEvidenceRepository {

    Mono<RegistrySnapshot> appendRegistry(RegistrySnapshot registry);

    Mono<TrafficReceipt> appendTraffic(TrafficObservation observation);

    Mono<CoverageReceipt> appendCoverage(CoverageInterval interval);

    Mono<ConsumerInventorySnapshot> appendConsumerInventory(ConsumerInventorySnapshot inventory);

    Mono<ConsumerInventorySnapshot> findLatestConsumerInventory(String registryHash);

    Mono<ClosureEvidence> appendClosureEvidence(ClosureEvidence evidence);

    Mono<ClosureEvidence> findLatestClosureEvidence(String registryHash);

    Mono<TrafficWindowSnapshot> readTrafficWindow(
        String registryHash,
        String entrypointId,
        Instant windowStart,
        Instant windowEnd
    );

    Mono<RetirementAssessment> appendAssessment(RetirementAssessment assessment);
}
