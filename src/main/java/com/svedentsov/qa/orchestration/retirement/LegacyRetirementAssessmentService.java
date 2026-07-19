package com.svedentsov.qa.orchestration.retirement;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import static com.svedentsov.qa.orchestration.retirement.LegacyRetirementContracts.*;

/** Coordinates an evidence read without changing or deleting any legacy implementation. */
public final class LegacyRetirementAssessmentService {

    private final RegistrySnapshot registry;
    private final LegacyRetirementEvidenceRepository repository;
    private final LegacyRetirementGate gate;
    private final LegacyConsumerInventoryScanner scanner;
    private final Clock clock;

    public LegacyRetirementAssessmentService(
        LegacyRetirementEvidenceRepository repository,
        Clock clock
    ) {
        this(
            LegacyEntrypointRegistry.current(),
            repository,
            new LegacyRetirementGate(),
            new LegacyConsumerInventoryScanner(),
            clock);
    }

    LegacyRetirementAssessmentService(
        RegistrySnapshot registry,
        LegacyRetirementEvidenceRepository repository,
        LegacyRetirementGate gate,
        LegacyConsumerInventoryScanner scanner,
        Clock clock
    ) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.repository = Objects.requireNonNull(repository, "repository");
        this.gate = Objects.requireNonNull(gate, "gate");
        this.scanner = Objects.requireNonNull(scanner, "scanner");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<ConsumerInventorySnapshot> scanAndStore(Path workspaceRoot, String sourceRevision) {
        ConsumerInventorySnapshot inventory = scanner.scan(
            workspaceRoot, registry, sourceRevision, clock.instant());
        return repository.appendRegistry(registry)
            .then(repository.appendConsumerInventory(inventory));
    }

    public Mono<RetirementAssessment> assess(
        Instant evidenceCutoff,
        String deployedSourceRevision
    ) {
        Instant cutoff = Objects.requireNonNull(evidenceCutoff, "evidenceCutoff");
        Instant evaluatedAt = clock.instant();
        Mono<Optional<ConsumerInventorySnapshot>> inventory = repository
            .findLatestConsumerInventory(registry.manifestHash())
            .map(Optional::of)
            .defaultIfEmpty(Optional.empty());
        Mono<Optional<ClosureEvidence>> closure = repository
            .findLatestClosureEvidence(registry.manifestHash())
            .map(Optional::of)
            .defaultIfEmpty(Optional.empty());
        Mono<Map<String, TrafficWindowSnapshot>> windows = Flux.fromIterable(registry.entries())
            .filter(entry -> entry.stage() == RetirementStage.ORCH_603 && entry.requiresTraffic())
            .concatMap(entry -> repository.readTrafficWindow(
                registry.manifestHash(),
                entry.id(),
                cutoff.minus(LegacyRetirementGate.REQUIRED_ZERO_TRAFFIC_WINDOW),
                cutoff))
            .collectMap(TrafficWindowSnapshot::entrypointId);

        return repository.appendRegistry(registry)
            .then(Mono.zip(inventory, closure, windows))
            .map(result -> gate.assess(
                registry,
                result.getT1(),
                result.getT3(),
                result.getT2(),
                deployedSourceRevision,
                cutoff,
                evaluatedAt))
            .flatMap(repository::appendAssessment);
    }
}
