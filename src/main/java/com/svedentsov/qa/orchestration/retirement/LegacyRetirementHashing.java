package com.svedentsov.qa.orchestration.retirement;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.retirement.LegacyRetirementContracts.*;

/** Deterministic hashes bind every proof to the exact catalog and source scan. */
public final class LegacyRetirementHashing {

    public String registryManifest(
        String version,
        RegistryCompleteness completeness,
        Collection<String> blockers,
        Collection<String> requiredRoots,
        Collection<LegacyEntrypoint> entries
    ) {
        Canonical value = canonical()
            .field(version)
            .field(completeness.name())
            .collection(blockers);
        value.collection(requiredRoots);
        entries.stream()
            .sorted(Comparator.comparing(LegacyEntrypoint::id))
            .forEach(entry -> value
                .field(entry.id())
                .field(entry.kind().name())
                .field(entry.stage().name())
                .field(entry.symbol())
                .field(entry.routeOrSignature())
                .field(entry.replacement())
                .field(entry.evidenceRequirement().name())
                .field(entry.probeStatus().name())
                .collection(entry.requiredProbeIds())
                .collection(entry.declarationPaths())
                .collection(entry.consumerTokens())
                .field(Boolean.toString(entry.frameworkWired()))
                .field(entry.owner()));
        return sha256(value.value());
    }

    public String consumerInventory(
        UUID snapshotId,
        String registryHash,
        String sourceRevision,
        Instant observedAt,
        InventoryStatus status,
        Collection<String> requestedRoots,
        Collection<String> scannedRoots,
        Collection<String> coveredEntrypointIds,
        Collection<ConsumerReference> consumers,
        Collection<String> unregisteredSymbols,
        Collection<String> scanErrors
    ) {
        Canonical value = canonical()
            .field(snapshotId.toString())
            .field(registryHash)
            .field(sourceRevision)
            .field(observedAt.toString())
            .field(status.name())
            .collection(requestedRoots)
            .collection(scannedRoots)
            .collection(coveredEntrypointIds);
        consumers.stream()
            .sorted(Comparator.comparing(ConsumerReference::entrypointId)
                .thenComparing(ConsumerReference::sourcePath)
                .thenComparing(reference -> reference.kind().name()))
            .forEach(reference -> value
                .field(reference.entrypointId())
                .field(reference.consumerId())
                .field(reference.sourcePath())
                .field(reference.kind().name())
                .field(reference.state().name())
                .field(reference.evidenceHash()));
        value.collection(unregisteredSymbols).collection(scanErrors);
        return sha256(value.value());
    }

    public String closureEvidence(
        UUID closureId,
        String registryHash,
        ClosureState compatibilityWindow,
        ClosureState rollbackWindow,
        String decisionReference,
        String decisionHash,
        Instant decidedAt
    ) {
        return sha256(canonical()
            .field(closureId.toString())
            .field(registryHash)
            .field(compatibilityWindow.name())
            .field(rollbackWindow.name())
            .field(decisionReference)
            .field(decisionHash)
            .field(decidedAt.toString())
            .value());
    }

    public String assessment(
        UUID assessmentId,
        String registryHash,
        String sourceRevision,
        String consumerSnapshotHash,
        String closureEvidenceHash,
        Instant evidenceCutoff,
        Instant evaluatedAt,
        RemovalVerdict verdict,
        Collection<Blocker> blockers,
        Map<String, EntrypointAssessment> entrypoints
    ) {
        Canonical value = canonical()
            .field(assessmentId.toString())
            .field(registryHash)
            .field(sourceRevision)
            .field(consumerSnapshotHash == null ? "" : consumerSnapshotHash)
            .field(closureEvidenceHash == null ? "" : closureEvidenceHash)
            .field(evidenceCutoff.toString())
            .field(evaluatedAt.toString())
            .field(verdict.name());
        appendBlockers(value, blockers);
        entrypoints.entrySet().stream()
            .sorted(Map.Entry.comparingByKey())
            .forEach(item -> {
                EntrypointAssessment entry = item.getValue();
                value.field(item.getKey())
                    .field(entry.verdict().name())
                    .field(Long.toString(entry.observedTraffic()))
                    .field(entry.lastTrafficAt() == null ? "" : entry.lastTrafficAt().toString());
                appendBlockers(value, entry.blockers());
            });
        return sha256(value.value());
    }

    public String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(
                (value == null ? "" : value).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    private void appendBlockers(Canonical value, Collection<Blocker> blockers) {
        blockers.stream()
            .sorted(Comparator.comparing((Blocker blocker) -> blocker.code().name())
                .thenComparing(Blocker::entrypointId)
                .thenComparing(Blocker::detail))
            .forEach(blocker -> value
                .field(blocker.code().name())
                .field(blocker.entrypointId())
                .field(blocker.detail()));
    }

    private Canonical canonical() {
        return new Canonical();
    }

    private static final class Canonical {
        private final StringBuilder value = new StringBuilder();

        Canonical field(String field) {
            String safe = field == null ? "" : field;
            value.append(safe.length()).append(':').append(safe).append(';');
            return this;
        }

        Canonical collection(Collection<String> values) {
            List<String> sorted = values == null
                ? List.of()
                : values.stream().sorted().toList();
            field(Integer.toString(sorted.size()));
            sorted.forEach(this::field);
            return this;
        }

        String value() {
            return value.toString();
        }
    }
}
