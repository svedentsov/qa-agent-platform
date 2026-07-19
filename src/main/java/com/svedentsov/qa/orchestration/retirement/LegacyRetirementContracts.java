package com.svedentsov.qa.orchestration.retirement;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Neutral contracts for proving that an old orchestration surface is no longer used.
 * None of these contracts authorizes code deletion; the strongest result is a review request.
 */
public final class LegacyRetirementContracts {

    private LegacyRetirementContracts() {
    }

    public enum EntrypointKind {
        HTTP_ROUTE,
        JAVA_API,
        HANDLER,
        CONSTRUCTOR_FAMILY,
        COMPATIBILITY_READER,
        INTERNAL_LEGACY_SUPPORT,
        MIGRATION_PROGRAM
    }

    public enum RetirementStage {
        ORCH_603,
        ORCH_604
    }

    public enum EvidenceRequirement {
        TRAFFIC_AND_CONSUMERS,
        CONSUMERS_ONLY,
        MIGRATION_PROOF
    }

    public enum ProbeStatus {
        NOT_CONNECTED,
        CONNECTED,
        NOT_REQUIRED
    }

    public enum RegistryCompleteness {
        INCOMPLETE,
        COMPLETE
    }

    public enum InventoryStatus {
        UNKNOWN,
        INCOMPLETE,
        COMPLETE
    }

    public enum ConsumerState {
        ACTIVE,
        UNKNOWN
    }

    public enum ConsumerReferenceKind {
        SOURCE_REFERENCE,
        FRAMEWORK_WIRING
    }

    public enum CoverageStatus {
        UNKNOWN,
        INCOMPLETE,
        COMPLETE
    }

    public enum ClosureState {
        UNKNOWN,
        OPEN,
        CLOSED
    }

    public enum RemovalVerdict {
        BLOCKED,
        READY_FOR_HUMAN_REVIEW
    }

    public enum BlockerCode {
        REGISTRY_INCOMPLETE,
        DEPENDENCY_OPEN,
        PROBE_NOT_CONNECTED,
        CONSUMER_INVENTORY_MISSING,
        CONSUMER_INVENTORY_INCOMPLETE,
        CONSUMER_INVENTORY_STALE,
        REGISTRY_HASH_MISMATCH,
        EVIDENCE_HASH_MISMATCH,
        SOURCE_REVISION_MISMATCH,
        SCAN_ROOT_MISSING,
        UNREGISTERED_LEGACY_SYMBOL,
        ACTIVE_CONSUMER,
        UNKNOWN_CONSUMER,
        TRAFFIC_WINDOW_MISSING,
        TRAFFIC_COVERAGE_INCOMPLETE,
        TRAFFIC_OBSERVED,
        WINDOW_TOO_SHORT,
        EVIDENCE_CUTOFF_STALE,
        CLOSURE_EVIDENCE_MISSING,
        COMPATIBILITY_WINDOW_OPEN,
        ROLLBACK_WINDOW_OPEN,
        MIGRATION_PROOF_REQUIRED
    }

    public record LegacyEntrypoint(
        String id,
        EntrypointKind kind,
        RetirementStage stage,
        String symbol,
        String routeOrSignature,
        String replacement,
        EvidenceRequirement evidenceRequirement,
        ProbeStatus probeStatus,
        Set<String> requiredProbeIds,
        Set<String> declarationPaths,
        Set<String> consumerTokens,
        boolean frameworkWired,
        String owner
    ) {
        public LegacyEntrypoint {
            id = requireText(id, "id");
            kind = Objects.requireNonNull(kind, "kind");
            stage = Objects.requireNonNull(stage, "stage");
            symbol = requireText(symbol, "symbol");
            routeOrSignature = requireText(routeOrSignature, "routeOrSignature");
            replacement = requireText(replacement, "replacement");
            evidenceRequirement = Objects.requireNonNull(evidenceRequirement, "evidenceRequirement");
            probeStatus = Objects.requireNonNull(probeStatus, "probeStatus");
            requiredProbeIds = immutableTextSetAllowEmpty(requiredProbeIds, "requiredProbeIds");
            declarationPaths = immutableTextSet(declarationPaths, "declarationPaths");
            consumerTokens = immutableTextSet(consumerTokens, "consumerTokens");
            owner = requireText(owner, "owner");
            if (evidenceRequirement == EvidenceRequirement.TRAFFIC_AND_CONSUMERS
                && probeStatus == ProbeStatus.NOT_REQUIRED) {
                throw new IllegalArgumentException("Traffic evidence requires a probe");
            }
            if (evidenceRequirement != EvidenceRequirement.TRAFFIC_AND_CONSUMERS
                && probeStatus == ProbeStatus.CONNECTED) {
                throw new IllegalArgumentException("A static-only entry cannot have a traffic probe");
            }
            if (probeStatus == ProbeStatus.CONNECTED && requiredProbeIds.isEmpty()) {
                throw new IllegalArgumentException("A connected entry must name every required probe");
            }
            if (probeStatus != ProbeStatus.CONNECTED && !requiredProbeIds.isEmpty()) {
                throw new IllegalArgumentException("Only connected entries can name required probes");
            }
        }

        public boolean requiresTraffic() {
            return evidenceRequirement == EvidenceRequirement.TRAFFIC_AND_CONSUMERS;
        }

        public boolean coversDeclaration(String relativePath) {
            String normalized = normalizePath(relativePath);
            return declarationPaths.stream().anyMatch(path -> path.endsWith("/")
                ? normalized.startsWith(path)
                : normalized.equals(path));
        }
    }

    public record RegistrySnapshot(
        String version,
        String manifestHash,
        RegistryCompleteness completeness,
        Set<String> blockers,
        Set<String> requiredScanRoots,
        List<LegacyEntrypoint> entries,
        Instant createdAt
    ) {
        public RegistrySnapshot {
            version = requireText(version, "version");
            manifestHash = requireHash(manifestHash, "manifestHash");
            completeness = Objects.requireNonNull(completeness, "completeness");
            blockers = immutableTextSetAllowEmpty(blockers, "blockers");
            requiredScanRoots = immutableTextSet(requiredScanRoots, "requiredScanRoots");
            entries = List.copyOf(Objects.requireNonNull(entries, "entries"));
            createdAt = Objects.requireNonNull(createdAt, "createdAt");
            if (entries.isEmpty()) {
                throw new IllegalArgumentException("entries must not be empty");
            }
            if (completeness == RegistryCompleteness.COMPLETE && !blockers.isEmpty()) {
                throw new IllegalArgumentException("A complete registry cannot contain blockers");
            }
            long uniqueIds = entries.stream().map(LegacyEntrypoint::id).distinct().count();
            if (uniqueIds != entries.size()) {
                throw new IllegalArgumentException("Legacy entrypoint ids must be unique");
            }
        }

        public LegacyEntrypoint requireEntry(String entrypointId) {
            return entries.stream()
                .filter(entry -> entry.id().equals(entrypointId))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                    "Unknown legacy entrypoint: " + entrypointId));
        }

        public Set<String> orch603EntrypointIds() {
            return entries.stream()
                .filter(entry -> entry.stage() == RetirementStage.ORCH_603)
                .map(LegacyEntrypoint::id)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        }
    }

    public record ConsumerReference(
        String entrypointId,
        String consumerId,
        String sourcePath,
        ConsumerReferenceKind kind,
        ConsumerState state,
        String evidenceHash
    ) {
        public ConsumerReference {
            entrypointId = requireText(entrypointId, "entrypointId");
            consumerId = requireText(consumerId, "consumerId");
            sourcePath = requireText(sourcePath, "sourcePath");
            kind = Objects.requireNonNull(kind, "kind");
            state = Objects.requireNonNull(state, "state");
            evidenceHash = requireHash(evidenceHash, "evidenceHash");
        }
    }

    public record ConsumerInventorySnapshot(
        UUID snapshotId,
        String registryHash,
        String sourceRevision,
        Instant observedAt,
        InventoryStatus status,
        Set<String> requestedRoots,
        Set<String> scannedRoots,
        Set<String> coveredEntrypointIds,
        List<ConsumerReference> consumers,
        Set<String> unregisteredLegacySymbols,
        List<String> scanErrors,
        String snapshotHash
    ) {
        public ConsumerInventorySnapshot {
            snapshotId = Objects.requireNonNull(snapshotId, "snapshotId");
            registryHash = requireHash(registryHash, "registryHash");
            sourceRevision = requireText(sourceRevision, "sourceRevision");
            observedAt = Objects.requireNonNull(observedAt, "observedAt");
            status = Objects.requireNonNull(status, "status");
            requestedRoots = immutableTextSet(requestedRoots, "requestedRoots");
            scannedRoots = immutableTextSetAllowEmpty(scannedRoots, "scannedRoots");
            coveredEntrypointIds = immutableTextSetAllowEmpty(
                coveredEntrypointIds, "coveredEntrypointIds");
            consumers = List.copyOf(Objects.requireNonNull(consumers, "consumers"));
            unregisteredLegacySymbols = immutableTextSetAllowEmpty(
                unregisteredLegacySymbols, "unregisteredLegacySymbols");
            scanErrors = List.copyOf(Objects.requireNonNull(scanErrors, "scanErrors"));
            snapshotHash = requireHash(snapshotHash, "snapshotHash");
            if (status == InventoryStatus.COMPLETE
                && (!scanErrors.isEmpty() || !scannedRoots.containsAll(requestedRoots))) {
                throw new IllegalArgumentException("A complete inventory cannot have scan gaps");
            }
        }

        public boolean hasConsumers(String entrypointId) {
            return consumers.stream().anyMatch(reference -> reference.entrypointId().equals(entrypointId));
        }
    }

    public record TrafficObservation(
        UUID eventId,
        String registryHash,
        String entrypointId,
        String probeId,
        String consumerHash,
        String correlationHash,
        Instant occurredAt,
        String idempotencyKey
    ) {
        public TrafficObservation {
            eventId = Objects.requireNonNull(eventId, "eventId");
            registryHash = requireHash(registryHash, "registryHash");
            entrypointId = requireText(entrypointId, "entrypointId");
            probeId = requireText(probeId, "probeId");
            consumerHash = requireHash(consumerHash, "consumerHash");
            correlationHash = requireHash(correlationHash, "correlationHash");
            occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
            idempotencyKey = requireText(idempotencyKey, "idempotencyKey");
        }
    }

    public record TrafficReceipt(UUID eventId, boolean createdNew) {
        public TrafficReceipt {
            eventId = Objects.requireNonNull(eventId, "eventId");
        }
    }

    public record CoverageInterval(
        UUID intervalId,
        String registryHash,
        String entrypointId,
        String probeId,
        String probeVersion,
        Instant startedAt,
        Instant endedAt,
        CoverageStatus status,
        long failedEventCount,
        String idempotencyKey
    ) {
        public CoverageInterval {
            intervalId = Objects.requireNonNull(intervalId, "intervalId");
            registryHash = requireHash(registryHash, "registryHash");
            entrypointId = requireText(entrypointId, "entrypointId");
            probeId = requireText(probeId, "probeId");
            probeVersion = requireText(probeVersion, "probeVersion");
            startedAt = Objects.requireNonNull(startedAt, "startedAt");
            endedAt = Objects.requireNonNull(endedAt, "endedAt");
            status = Objects.requireNonNull(status, "status");
            if (failedEventCount < 0) {
                throw new IllegalArgumentException("failedEventCount must not be negative");
            }
            if (status == CoverageStatus.COMPLETE && failedEventCount > 0) {
                throw new IllegalArgumentException(
                    "Coverage with failed event writes cannot be complete");
            }
            idempotencyKey = requireText(idempotencyKey, "idempotencyKey");
            if (!endedAt.isAfter(startedAt)) {
                throw new IllegalArgumentException("Coverage interval must have a positive duration");
            }
        }
    }

    public record CoverageReceipt(UUID intervalId, boolean createdNew) {
        public CoverageReceipt {
            intervalId = Objects.requireNonNull(intervalId, "intervalId");
        }
    }

    public record TrafficWindowSnapshot(
        String registryHash,
        String entrypointId,
        Instant windowStart,
        Instant windowEnd,
        CoverageStatus coverageStatus,
        long trafficCount,
        Instant lastTrafficAt,
        long incompleteIntervalCount,
        long requiredProbeCount,
        long continuouslyCoveredProbeCount
    ) {
        public TrafficWindowSnapshot {
            registryHash = requireHash(registryHash, "registryHash");
            entrypointId = requireText(entrypointId, "entrypointId");
            windowStart = Objects.requireNonNull(windowStart, "windowStart");
            windowEnd = Objects.requireNonNull(windowEnd, "windowEnd");
            coverageStatus = Objects.requireNonNull(coverageStatus, "coverageStatus");
            if (!windowEnd.isAfter(windowStart)) {
                throw new IllegalArgumentException("Traffic window must have a positive duration");
            }
            if (trafficCount < 0 || incompleteIntervalCount < 0
                || requiredProbeCount < 0 || continuouslyCoveredProbeCount < 0
                || continuouslyCoveredProbeCount > requiredProbeCount) {
                throw new IllegalArgumentException("Traffic counters must not be negative");
            }
        }
    }

    public record ClosureEvidence(
        UUID closureId,
        String registryHash,
        ClosureState compatibilityWindow,
        ClosureState rollbackWindow,
        String decisionReference,
        String decisionHash,
        Instant decidedAt,
        String evidenceHash,
        String idempotencyKey
    ) {
        public ClosureEvidence {
            closureId = Objects.requireNonNull(closureId, "closureId");
            registryHash = requireHash(registryHash, "registryHash");
            compatibilityWindow = Objects.requireNonNull(compatibilityWindow, "compatibilityWindow");
            rollbackWindow = Objects.requireNonNull(rollbackWindow, "rollbackWindow");
            decisionReference = requireText(decisionReference, "decisionReference");
            decisionHash = requireHash(decisionHash, "decisionHash");
            decidedAt = Objects.requireNonNull(decidedAt, "decidedAt");
            evidenceHash = requireHash(evidenceHash, "evidenceHash");
            idempotencyKey = requireText(idempotencyKey, "idempotencyKey");
        }
    }

    public record Blocker(BlockerCode code, String entrypointId, String detail) {
        public Blocker {
            code = Objects.requireNonNull(code, "code");
            entrypointId = entrypointId == null ? "" : entrypointId.trim();
            detail = requireText(detail, "detail");
        }
    }

    public record EntrypointAssessment(
        String entrypointId,
        RemovalVerdict verdict,
        List<Blocker> blockers,
        long observedTraffic,
        Instant lastTrafficAt
    ) {
        public EntrypointAssessment {
            entrypointId = requireText(entrypointId, "entrypointId");
            verdict = Objects.requireNonNull(verdict, "verdict");
            blockers = List.copyOf(Objects.requireNonNull(blockers, "blockers"));
            if (observedTraffic < 0) {
                throw new IllegalArgumentException("observedTraffic must not be negative");
            }
            if (verdict == RemovalVerdict.READY_FOR_HUMAN_REVIEW && !blockers.isEmpty()) {
                throw new IllegalArgumentException("A ready entrypoint cannot have blockers");
            }
        }
    }

    public record RetirementAssessment(
        UUID assessmentId,
        String registryHash,
        String sourceRevision,
        String consumerSnapshotHash,
        String closureEvidenceHash,
        Instant evidenceCutoff,
        Instant evaluatedAt,
        RemovalVerdict verdict,
        List<Blocker> blockers,
        Map<String, EntrypointAssessment> entrypoints,
        String assessmentHash
    ) {
        public RetirementAssessment {
            assessmentId = Objects.requireNonNull(assessmentId, "assessmentId");
            registryHash = requireHash(registryHash, "registryHash");
            sourceRevision = requireText(sourceRevision, "sourceRevision");
            consumerSnapshotHash = optionalHash(consumerSnapshotHash, "consumerSnapshotHash");
            closureEvidenceHash = optionalHash(closureEvidenceHash, "closureEvidenceHash");
            evidenceCutoff = Objects.requireNonNull(evidenceCutoff, "evidenceCutoff");
            evaluatedAt = Objects.requireNonNull(evaluatedAt, "evaluatedAt");
            verdict = Objects.requireNonNull(verdict, "verdict");
            blockers = List.copyOf(Objects.requireNonNull(blockers, "blockers"));
            entrypoints = java.util.Collections.unmodifiableMap(
                new java.util.TreeMap<>(Objects.requireNonNull(entrypoints, "entrypoints")));
            assessmentHash = requireHash(assessmentHash, "assessmentHash");
            if (verdict == RemovalVerdict.READY_FOR_HUMAN_REVIEW && !blockers.isEmpty()) {
                throw new IllegalArgumentException("A ready assessment cannot have blockers");
            }
        }
    }

    static String normalizePath(String value) {
        return requireText(value, "path").replace('\\', '/');
    }

    static String requireHash(String value, String name) {
        String normalized = requireText(value, name).toLowerCase(java.util.Locale.ROOT);
        if (!normalized.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(name + " must be a lowercase SHA-256 hash");
        }
        return normalized;
    }

    private static String optionalHash(String value, String name) {
        return value == null || value.isBlank() ? "" : requireHash(value, name);
    }

    private static String requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value.trim();
    }

    private static Set<String> immutableTextSet(Set<String> values, String name) {
        Set<String> result = immutableTextSetAllowEmpty(values, name);
        if (result.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be empty");
        }
        return result;
    }

    private static Set<String> immutableTextSetAllowEmpty(Set<String> values, String name) {
        Objects.requireNonNull(values, name);
        java.util.TreeSet<String> copy = new java.util.TreeSet<>();
        for (String value : values) {
            copy.add(requireText(value, name));
        }
        return java.util.Collections.unmodifiableSet(copy);
    }
}
