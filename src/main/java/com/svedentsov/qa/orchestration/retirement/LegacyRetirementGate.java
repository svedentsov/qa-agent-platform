package com.svedentsov.qa.orchestration.retirement;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.retirement.LegacyRetirementContracts.*;

/** Fail-closed proof gate. A successful result still requires a separate human removal review. */
public final class LegacyRetirementGate {

    public static final Duration REQUIRED_ZERO_TRAFFIC_WINDOW = Duration.ofDays(30);
    public static final Duration MAX_INVENTORY_AGE = Duration.ofHours(24);
    public static final Duration MIN_EVIDENCE_SETTLEMENT_AGE = Duration.ofMinutes(11);
    public static final Duration MAX_EVIDENCE_CUTOFF_AGE = Duration.ofMinutes(15);
    private static final Duration MAX_FUTURE_CLOCK_SKEW = Duration.ofMinutes(1);

    private final LegacyRetirementHashing hashing;

    public LegacyRetirementGate() {
        this(new LegacyRetirementHashing());
    }

    LegacyRetirementGate(LegacyRetirementHashing hashing) {
        this.hashing = Objects.requireNonNull(hashing, "hashing");
    }

    public RetirementAssessment assess(
        RegistrySnapshot registry,
        Optional<ConsumerInventorySnapshot> consumerInventory,
        Map<String, TrafficWindowSnapshot> trafficWindows,
        Optional<ClosureEvidence> closureEvidence,
        String expectedSourceRevision,
        Instant evidenceCutoff,
        Instant evaluatedAt
    ) {
        Objects.requireNonNull(registry, "registry");
        Objects.requireNonNull(consumerInventory, "consumerInventory");
        Objects.requireNonNull(trafficWindows, "trafficWindows");
        Objects.requireNonNull(closureEvidence, "closureEvidence");
        if (expectedSourceRevision == null || expectedSourceRevision.isBlank()) {
            throw new IllegalArgumentException("expectedSourceRevision must not be blank");
        }
        String sourceRevision = expectedSourceRevision.trim();
        Objects.requireNonNull(evidenceCutoff, "evidenceCutoff");
        Objects.requireNonNull(evaluatedAt, "evaluatedAt");

        List<Blocker> global = globalBlockers(
            registry, consumerInventory, closureEvidence, sourceRevision, evidenceCutoff, evaluatedAt);
        Map<String, EntrypointAssessment> entryAssessments = new LinkedHashMap<>();
        List<Blocker> all = new ArrayList<>(global);
        List<LegacyEntrypoint> candidates = registry.entries().stream()
            .filter(entry -> entry.stage() == RetirementStage.ORCH_603)
            .sorted(Comparator.comparing(LegacyEntrypoint::id))
            .toList();

        for (LegacyEntrypoint entry : candidates) {
            List<Blocker> local = entryBlockers(
                entry, registry, consumerInventory, trafficWindows.get(entry.id()), evidenceCutoff);
            all.addAll(local);
            TrafficWindowSnapshot window = trafficWindows.get(entry.id());
            RemovalVerdict entryVerdict = global.isEmpty() && local.isEmpty()
                ? RemovalVerdict.READY_FOR_HUMAN_REVIEW
                : RemovalVerdict.BLOCKED;
            entryAssessments.put(entry.id(), new EntrypointAssessment(
                entry.id(),
                entryVerdict,
                orderedDistinct(local),
                window == null ? 0 : window.trafficCount(),
                window == null ? null : window.lastTrafficAt()));
        }

        List<Blocker> blockers = orderedDistinct(all);
        RemovalVerdict verdict = blockers.isEmpty()
            ? RemovalVerdict.READY_FOR_HUMAN_REVIEW
            : RemovalVerdict.BLOCKED;
        String consumerHash = consumerInventory.map(ConsumerInventorySnapshot::snapshotHash).orElse("");
        String closureHash = closureEvidence.map(ClosureEvidence::evidenceHash).orElse("");
        UUID assessmentId = UUID.randomUUID();
        String assessmentHash = hashing.assessment(
            assessmentId,
            registry.manifestHash(),
            sourceRevision,
            consumerHash,
            closureHash,
            evidenceCutoff,
            evaluatedAt,
            verdict,
            blockers,
            entryAssessments);
        return new RetirementAssessment(
            assessmentId,
            registry.manifestHash(),
            sourceRevision,
            consumerHash,
            closureHash,
            evidenceCutoff,
            evaluatedAt,
            verdict,
            blockers,
            entryAssessments,
            assessmentHash);
    }

    private List<Blocker> globalBlockers(
        RegistrySnapshot registry,
        Optional<ConsumerInventorySnapshot> inventory,
        Optional<ClosureEvidence> closure,
        String expectedSourceRevision,
        Instant cutoff,
        Instant evaluatedAt
    ) {
        List<Blocker> blockers = new ArrayList<>();
        String calculatedManifest = hashing.registryManifest(
            registry.version(), registry.completeness(), registry.blockers(),
            registry.requiredScanRoots(), registry.entries());
        if (!calculatedManifest.equals(registry.manifestHash())) {
            blockers.add(blocker(BlockerCode.EVIDENCE_HASH_MISMATCH, "",
                "Registry manifest hash does not match its entries"));
        }
        if (registry.completeness() != RegistryCompleteness.COMPLETE) {
            blockers.add(blocker(BlockerCode.REGISTRY_INCOMPLETE, "",
                "Architecture registry is not approved as complete"));
        }
        registry.blockers().stream().sorted().forEach(detail -> blockers.add(
            blocker(BlockerCode.DEPENDENCY_OPEN, "", detail)));

        Duration cutoffAge = Duration.between(cutoff, evaluatedAt);
        if (cutoff.isAfter(evaluatedAt.plus(MAX_FUTURE_CLOCK_SKEW))
            || cutoffAge.compareTo(MIN_EVIDENCE_SETTLEMENT_AGE) < 0
            || cutoffAge.compareTo(MAX_EVIDENCE_CUTOFF_AGE) > 0) {
            blockers.add(blocker(BlockerCode.EVIDENCE_CUTOFF_STALE, "",
                "Traffic evidence cutoff is outside the 11-to-15-minute settlement interval"));
        }

        if (inventory.isEmpty()) {
            blockers.add(blocker(BlockerCode.CONSUMER_INVENTORY_MISSING, "",
                "No consumer inventory was supplied"));
        } else {
            ConsumerInventorySnapshot value = inventory.orElseThrow();
            if (!value.registryHash().equals(registry.manifestHash())) {
                blockers.add(blocker(BlockerCode.REGISTRY_HASH_MISMATCH, "",
                    "Consumer inventory belongs to another registry"));
            }
            if (!value.sourceRevision().equals(expectedSourceRevision)) {
                blockers.add(blocker(BlockerCode.SOURCE_REVISION_MISMATCH, "",
                    "Consumer inventory was built for another source revision"));
            }
            String calculated = hashing.consumerInventory(
                value.snapshotId(), value.registryHash(), value.sourceRevision(),
                value.observedAt(), value.status(),
                value.requestedRoots(), value.scannedRoots(), value.coveredEntrypointIds(),
                value.consumers(), value.unregisteredLegacySymbols(), value.scanErrors());
            if (!calculated.equals(value.snapshotHash())) {
                blockers.add(blocker(BlockerCode.EVIDENCE_HASH_MISMATCH, "",
                    "Consumer inventory hash is invalid"));
            }
            if (value.status() != InventoryStatus.COMPLETE || !value.scanErrors().isEmpty()) {
                blockers.add(blocker(BlockerCode.CONSUMER_INVENTORY_INCOMPLETE, "",
                    "Consumer scan is incomplete or contains read errors"));
            }
            if (!value.requestedRoots().containsAll(registry.requiredScanRoots())
                || !value.scannedRoots().containsAll(registry.requiredScanRoots())) {
                blockers.add(blocker(BlockerCode.SCAN_ROOT_MISSING, "",
                    "Not every required source root was scanned"));
            }
            if (!value.coveredEntrypointIds().containsAll(registry.orch603EntrypointIds())) {
                blockers.add(blocker(BlockerCode.CONSUMER_INVENTORY_INCOMPLETE, "",
                    "Consumer scan does not cover every ORCH-603 entrypoint"));
            }
            if (value.observedAt().isAfter(evaluatedAt.plus(MAX_FUTURE_CLOCK_SKEW))
                || Duration.between(value.observedAt(), evaluatedAt).compareTo(MAX_INVENTORY_AGE) > 0) {
                blockers.add(blocker(BlockerCode.CONSUMER_INVENTORY_STALE, "",
                    "Consumer inventory is older than 24 hours"));
            }
            value.unregisteredLegacySymbols().stream().sorted().forEach(symbol -> blockers.add(
                blocker(BlockerCode.UNREGISTERED_LEGACY_SYMBOL, "", symbol)));
            Set<String> knownIds = registry.entries().stream()
                .map(LegacyEntrypoint::id)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
            value.consumers().stream()
                .filter(reference -> !knownIds.contains(reference.entrypointId()))
                .forEach(reference -> blockers.add(blocker(
                    BlockerCode.UNREGISTERED_LEGACY_SYMBOL,
                    "",
                    "Consumer references unknown entrypoint " + reference.entrypointId())));
        }

        if (closure.isEmpty()) {
            blockers.add(blocker(BlockerCode.CLOSURE_EVIDENCE_MISSING, "",
                "Compatibility and rollback closure evidence is missing"));
        } else {
            ClosureEvidence value = closure.orElseThrow();
            if (!value.registryHash().equals(registry.manifestHash())) {
                blockers.add(blocker(BlockerCode.REGISTRY_HASH_MISMATCH, "",
                    "Closure evidence belongs to another registry"));
            }
            String calculated = hashing.closureEvidence(
                value.closureId(), value.registryHash(),
                value.compatibilityWindow(), value.rollbackWindow(),
                value.decisionReference(), value.decisionHash(), value.decidedAt());
            if (!calculated.equals(value.evidenceHash())) {
                blockers.add(blocker(BlockerCode.EVIDENCE_HASH_MISMATCH, "",
                    "Closure evidence hash is invalid"));
            }
            if (value.compatibilityWindow() != ClosureState.CLOSED) {
                blockers.add(blocker(BlockerCode.COMPATIBILITY_WINDOW_OPEN, "",
                    "Compatibility window is not closed by an approved decision"));
            }
            if (value.rollbackWindow() != ClosureState.CLOSED) {
                blockers.add(blocker(BlockerCode.ROLLBACK_WINDOW_OPEN, "",
                    "Rollback window is not closed by an approved decision"));
            }
            if (value.decidedAt().isAfter(evaluatedAt.plus(MAX_FUTURE_CLOCK_SKEW))) {
                blockers.add(blocker(BlockerCode.CLOSURE_EVIDENCE_MISSING, "",
                    "Closure decision is future-dated"));
            }
        }
        return blockers;
    }

    private List<Blocker> entryBlockers(
        LegacyEntrypoint entry,
        RegistrySnapshot registry,
        Optional<ConsumerInventorySnapshot> inventory,
        TrafficWindowSnapshot traffic,
        Instant cutoff
    ) {
        List<Blocker> blockers = new ArrayList<>();
        inventory.ifPresent(value -> value.consumers().stream()
            .filter(reference -> reference.entrypointId().equals(entry.id()))
            .forEach(reference -> blockers.add(blocker(
                reference.state() == ConsumerState.ACTIVE
                    ? BlockerCode.ACTIVE_CONSUMER
                    : BlockerCode.UNKNOWN_CONSUMER,
                entry.id(),
                reference.sourcePath()))));

        if (!entry.requiresTraffic()) {
            return blockers;
        }
        if (entry.probeStatus() != ProbeStatus.CONNECTED) {
            blockers.add(blocker(BlockerCode.PROBE_NOT_CONNECTED, entry.id(),
                "The runtime probe is not connected"));
        }
        if (traffic == null) {
            blockers.add(blocker(BlockerCode.TRAFFIC_WINDOW_MISSING, entry.id(),
                "No durable traffic window was found"));
            return blockers;
        }
        if (!traffic.registryHash().equals(registry.manifestHash())
            || !traffic.entrypointId().equals(entry.id())) {
            blockers.add(blocker(BlockerCode.REGISTRY_HASH_MISMATCH, entry.id(),
                "Traffic window belongs to another registry or entrypoint"));
        }
        if (!traffic.windowEnd().equals(cutoff)
            || Duration.between(traffic.windowStart(), traffic.windowEnd())
                .compareTo(REQUIRED_ZERO_TRAFFIC_WINDOW) < 0) {
            blockers.add(blocker(BlockerCode.WINDOW_TOO_SHORT, entry.id(),
                "Traffic evidence does not cover the exact 30-day cutoff"));
        }
        if (traffic.coverageStatus() != CoverageStatus.COMPLETE
            || traffic.incompleteIntervalCount() > 0
            || traffic.requiredProbeCount() != entry.requiredProbeIds().size()
            || traffic.continuouslyCoveredProbeCount() != traffic.requiredProbeCount()) {
            blockers.add(blocker(BlockerCode.TRAFFIC_COVERAGE_INCOMPLETE, entry.id(),
                "Every required probe must have continuous coverage without unknown intervals"));
        }
        if (traffic.trafficCount() > 0 || traffic.lastTrafficAt() != null) {
            blockers.add(blocker(BlockerCode.TRAFFIC_OBSERVED, entry.id(),
                "At least one call was observed during the 30-day window"));
        }
        return blockers;
    }

    private Blocker blocker(BlockerCode code, String entrypointId, String detail) {
        return new Blocker(code, entrypointId, detail);
    }

    private List<Blocker> orderedDistinct(List<Blocker> blockers) {
        return blockers.stream()
            .distinct()
            .sorted(Comparator.comparing((Blocker blocker) -> blocker.code().name())
                .thenComparing(Blocker::entrypointId)
                .thenComparing(Blocker::detail))
            .toList();
    }
}
