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

import static com.svedentsov.qa.orchestration.retirement.Orch604RetirementContracts.*;

/** Deterministic SHA-256 bindings for every ORCH-604 catalog and evidence layer. */
public final class Orch604RetirementHashing {

    public static final String EMPTY_REFERENCE_SET_HASH = sha256Value("orch-604:empty-reference-set:v1");
    public static final String EMPTY_BACKFILL_SET_HASH = sha256Value("orch-604:empty-backfill-id-set:v1");
    public static final String NOT_APPLICABLE_HASH = sha256Value("orch-604:not-applicable:v1");

    public String assetDefinition(RetirementAsset asset) {
        return sha256(canonical()
            .field(asset.id())
            .field(asset.kind().name())
            .field(asset.symbol())
            .field(asset.owner())
            .field(asset.replacement())
            .field(asset.exitCondition())
            .collection(asset.sourcePaths())
            .collection(asset.referenceTokens())
            .collection(asset.schemaObjects())
            .field(asset.backfillProofScope())
            .value());
    }

    public String catalogManifest(
        String version,
        CatalogCompleteness completeness,
        Collection<String> blockers,
        Collection<String> requiredRoots,
        Collection<RetirementAsset> assets
    ) {
        Canonical value = canonical()
            .field(version)
            .field(completeness.name())
            .collection(blockers)
            .collection(requiredRoots);
        assets.stream().sorted(Comparator.comparing(RetirementAsset::id)).forEach(asset ->
            value.field(assetDefinition(asset)));
        return sha256(value.value());
    }

    public String backfillProof(
        String scope,
        BackfillStatus status,
        String sourceRevision,
        String runKey,
        long sourceCount,
        long targetCount,
        long failedCount,
        long pendingCount,
        long deadLetterCount,
        String sourceSetHash,
        String targetSetHash,
        String checkpointHash,
        Instant completedAt
    ) {
        return sha256(canonical()
            .field(scope)
            .field(status.name())
            .field(sourceRevision)
            .field(runKey)
            .field(Long.toString(sourceCount))
            .field(Long.toString(targetCount))
            .field(Long.toString(failedCount))
            .field(Long.toString(pendingCount))
            .field(Long.toString(deadLetterCount))
            .field(sourceSetHash)
            .field(targetSetHash)
            .field(checkpointHash)
            .field(completedAt == null ? "" : completedAt.toString())
            .value());
    }

    public String backfillProof(BackfillProof proof) {
        return backfillProof(
            proof.scope(), proof.status(), proof.sourceRevision(), proof.runKey(),
            proof.sourceCount(), proof.targetCount(), proof.failedCount(),
            proof.pendingCount(), proof.deadLetterCount(), proof.sourceSetHash(),
            proof.targetSetHash(), proof.checkpointHash(), proof.completedAt());
    }

    public String assetEvidence(
        String assetId,
        String definitionHash,
        String sourceRevision,
        Instant observedAt,
        EvidenceStatus status,
        SchemaStatus schemaStatus,
        LifecycleStatus lifecycleStatus,
        long referenceCount,
        String referencesHash,
        BackfillProof backfillProof,
        WindowStatus compatibilityWindow,
        WindowStatus rollbackWindow,
        String closureDecisionReference,
        String closureDecisionHash,
        Instant closureDecidedAt
    ) {
        return sha256(canonical()
            .field(assetId)
            .field(definitionHash)
            .field(sourceRevision)
            .field(observedAt.toString())
            .field(status.name())
            .field(schemaStatus.name())
            .field(lifecycleStatus.name())
            .field(Long.toString(referenceCount))
            .field(referencesHash)
            .field(backfillProof.proofHash())
            .field(compatibilityWindow.name())
            .field(rollbackWindow.name())
            .field(closureDecisionReference)
            .field(closureDecisionHash)
            .field(closureDecidedAt.toString())
            .value());
    }

    public String assetEvidence(AssetEvidence evidence) {
        return assetEvidence(
            evidence.assetId(), evidence.definitionHash(), evidence.sourceRevision(),
            evidence.observedAt(), evidence.status(), evidence.schemaStatus(),
            evidence.lifecycleStatus(), evidence.referenceCount(), evidence.referencesHash(),
            evidence.backfillProof(), evidence.compatibilityWindow(), evidence.rollbackWindow(),
            evidence.closureDecisionReference(), evidence.closureDecisionHash(),
            evidence.closureDecidedAt());
    }

    public String inventorySnapshot(
        UUID snapshotId,
        String catalogHash,
        String sourceRevision,
        Instant observedAt,
        EvidenceStatus status,
        Collection<String> requestedRoots,
        Collection<String> scannedRoots,
        Collection<AssetEvidence> assets,
        Collection<String> unknownSchemaObjects,
        Collection<String> scanErrors
    ) {
        Canonical value = canonical()
            .field(snapshotId.toString())
            .field(catalogHash)
            .field(sourceRevision)
            .field(observedAt.toString())
            .field(status.name())
            .collection(requestedRoots)
            .collection(scannedRoots);
        assets.stream().sorted(Comparator.comparing(AssetEvidence::assetId))
            .forEach(asset -> value.field(asset.evidenceHash()));
        value.collection(unknownSchemaObjects).collection(scanErrors);
        return sha256(value.value());
    }

    public String inventorySnapshot(InventorySnapshot snapshot) {
        return inventorySnapshot(
            snapshot.snapshotId(), snapshot.catalogHash(), snapshot.sourceRevision(),
            snapshot.observedAt(), snapshot.status(), snapshot.requestedRoots(),
            snapshot.scannedRoots(), snapshot.assets(), snapshot.unknownSchemaObjects(),
            snapshot.scanErrors());
    }

    public String orch603Completion(
        UUID evidenceId,
        Orch603Status status,
        String sourceRevision,
        String registryHash,
        String assessmentHash,
        String decisionReference,
        String decisionHash,
        Instant completedAt
    ) {
        return sha256(canonical()
            .field(evidenceId.toString())
            .field(status.name())
            .field(sourceRevision)
            .field(registryHash)
            .field(assessmentHash)
            .field(decisionReference)
            .field(decisionHash)
            .field(completedAt.toString())
            .value());
    }

    public String orch603Completion(Orch603CompletionEvidence evidence) {
        return orch603Completion(
            evidence.evidenceId(), evidence.status(), evidence.sourceRevision(),
            evidence.registryHash(), evidence.assessmentHash(),
            evidence.completionDecisionReference(), evidence.completionDecisionHash(),
            evidence.completedAt());
    }

    public String assessment(
        UUID assessmentId,
        String catalogHash,
        String sourceRevision,
        Instant evaluatedAt,
        Verdict verdict,
        Collection<Blocker> blockers,
        Map<String, AssetAssessment> assets
    ) {
        Canonical value = canonical()
            .field(assessmentId.toString())
            .field(catalogHash)
            .field(sourceRevision)
            .field(evaluatedAt.toString())
            .field(verdict.name());
        appendBlockers(value, blockers);
        assets.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> {
            value.field(entry.getKey()).field(entry.getValue().verdict().name());
            appendBlockers(value, entry.getValue().blockers());
        });
        return sha256(value.value());
    }

    public String sha256(String value) {
        return sha256Value(value);
    }

    private void appendBlockers(Canonical value, Collection<Blocker> blockers) {
        blockers.stream()
            .sorted(Comparator.comparing((Blocker blocker) -> blocker.code().name())
                .thenComparing(Blocker::assetId)
                .thenComparing(Blocker::detail))
            .forEach(blocker -> value
                .field(blocker.code().name())
                .field(blocker.assetId())
                .field(blocker.detail()));
    }

    private static String sha256Value(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(
                (value == null ? "" : value).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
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
            List<String> sorted = values == null ? List.of() : values.stream().sorted().toList();
            field(Integer.toString(sorted.size()));
            sorted.forEach(this::field);
            return this;
        }

        String value() {
            return value.toString();
        }
    }
}
