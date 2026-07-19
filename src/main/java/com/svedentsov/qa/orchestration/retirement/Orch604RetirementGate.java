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
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.svedentsov.qa.orchestration.retirement.Orch604RetirementContracts.*;

/**
 * Fail-closed ORCH-604 preparation gate. Its strongest result is a request for human review;
 * it never deletes flags, helpers, Java code or database objects.
 */
public final class Orch604RetirementGate {

    public static final Duration MAX_INVENTORY_AGE = Duration.ofHours(24);
    private static final Duration MAX_FUTURE_CLOCK_SKEW = Duration.ofMinutes(1);

    private final Orch604RetirementHashing hashing;

    public Orch604RetirementGate() {
        this(new Orch604RetirementHashing());
    }

    Orch604RetirementGate(Orch604RetirementHashing hashing) {
        this.hashing = Objects.requireNonNull(hashing, "hashing");
    }

    public RetirementAssessment assess(
        RetirementCatalog catalog,
        Optional<Orch603CompletionEvidence> orch603Evidence,
        Optional<InventorySnapshot> inventory,
        String expectedSourceRevision,
        Instant evaluatedAt
    ) {
        Objects.requireNonNull(catalog, "catalog");
        Objects.requireNonNull(orch603Evidence, "orch603Evidence");
        Objects.requireNonNull(inventory, "inventory");
        String revision = Orch604RetirementContracts.requireText(
            expectedSourceRevision, "expectedSourceRevision");
        Objects.requireNonNull(evaluatedAt, "evaluatedAt");

        List<Blocker> global = globalBlockers(
            catalog, orch603Evidence, inventory, revision, evaluatedAt);
        Map<String, AssetEvidence> supplied = inventory
            .map(snapshot -> snapshot.assets().stream().collect(Collectors.toMap(
                AssetEvidence::assetId, Function.identity())))
            .orElseGet(Map::of);

        List<Blocker> all = new ArrayList<>(global);
        Map<String, AssetAssessment> assetAssessments = new LinkedHashMap<>();
        catalog.assets().stream().sorted(Comparator.comparing(RetirementAsset::id)).forEach(asset -> {
            List<Blocker> local = assetBlockers(
                asset, supplied.get(asset.id()), revision, evaluatedAt);
            all.addAll(local);
            Verdict verdict = global.isEmpty() && local.isEmpty()
                ? Verdict.READY_FOR_HUMAN_REVIEW
                : Verdict.BLOCKED;
            assetAssessments.put(asset.id(), new AssetAssessment(
                asset.id(), verdict, orderedDistinct(local)));
        });

        inventory.ifPresent(snapshot -> {
            Set<String> known = catalog.assets().stream()
                .map(RetirementAsset::id)
                .collect(Collectors.toUnmodifiableSet());
            snapshot.assets().stream()
                .filter(asset -> !known.contains(asset.assetId()))
                .forEach(asset -> all.add(blocker(
                    BlockerCode.UNKNOWN_ASSET, asset.assetId(),
                    "Inventory contains an asset absent from the reviewed catalog")));
        });

        List<Blocker> blockers = orderedDistinct(all);
        Verdict verdict = blockers.isEmpty()
            ? Verdict.READY_FOR_HUMAN_REVIEW
            : Verdict.BLOCKED;
        UUID assessmentId = UUID.randomUUID();
        String assessmentHash = hashing.assessment(
            assessmentId, catalog.manifestHash(), revision, evaluatedAt,
            verdict, blockers, assetAssessments);
        return new RetirementAssessment(
            assessmentId, catalog.manifestHash(), revision, evaluatedAt,
            verdict, blockers, assetAssessments, assessmentHash);
    }

    private List<Blocker> globalBlockers(
        RetirementCatalog catalog,
        Optional<Orch603CompletionEvidence> orch603,
        Optional<InventorySnapshot> inventory,
        String revision,
        Instant evaluatedAt
    ) {
        List<Blocker> blockers = new ArrayList<>();
        String manifest = hashing.catalogManifest(
            catalog.version(), catalog.completeness(), catalog.blockers(),
            catalog.requiredScanRoots(), catalog.assets());
        if (!manifest.equals(catalog.manifestHash())) {
            blockers.add(blocker(BlockerCode.CATALOG_HASH_MISMATCH, "",
                "Catalog manifest does not match the reviewed asset definitions"));
        }
        if (catalog.completeness() != CatalogCompleteness.COMPLETE || !catalog.blockers().isEmpty()) {
            blockers.add(blocker(BlockerCode.CATALOG_INCOMPLETE, "",
                "ORCH-604 catalog is not approved as complete"));
        }

        if (orch603.isEmpty()) {
            blockers.add(blocker(BlockerCode.ORCH_603_EVIDENCE_MISSING, "",
                "ORCH-603 completion evidence is absent"));
        } else {
            Orch603CompletionEvidence proof = orch603.orElseThrow();
            if (!hashing.orch603Completion(proof).equals(proof.evidenceHash())) {
                blockers.add(blocker(BlockerCode.ORCH_603_EVIDENCE_HASH_MISMATCH, "",
                    "ORCH-603 completion evidence hash is invalid"));
            }
            if (!proof.registryHash().equals(LegacyEntrypointRegistry.current().manifestHash())) {
                blockers.add(blocker(BlockerCode.ORCH_603_REGISTRY_HASH_MISMATCH, "",
                    "ORCH-603 completion belongs to another legacy registry manifest"));
            }
            if (!proof.sourceRevision().equals(revision)) {
                blockers.add(blocker(BlockerCode.SOURCE_REVISION_MISMATCH, "",
                    "ORCH-603 completion belongs to another source revision"));
            }
            if (proof.status() != Orch603Status.COMPLETED
                    || proof.completionDecisionReference().isBlank()) {
                blockers.add(blocker(BlockerCode.ORCH_603_NOT_COMPLETED, "",
                    "READY_FOR_HUMAN_REVIEW is not completion of ORCH-603"));
            }
            if (proof.completedAt().isAfter(evaluatedAt.plus(MAX_FUTURE_CLOCK_SKEW))) {
                blockers.add(blocker(BlockerCode.ORCH_603_NOT_COMPLETED, "",
                    "ORCH-603 completion evidence is future-dated"));
            }
        }

        if (inventory.isEmpty()) {
            blockers.add(blocker(BlockerCode.INVENTORY_MISSING, "",
                "No ORCH-604 inventory evidence was supplied"));
            return blockers;
        }

        InventorySnapshot snapshot = inventory.orElseThrow();
        if (!hashing.inventorySnapshot(snapshot).equals(snapshot.snapshotHash())) {
            blockers.add(blocker(BlockerCode.INVENTORY_HASH_MISMATCH, "",
                "Inventory snapshot hash is invalid"));
        }
        if (!snapshot.catalogHash().equals(catalog.manifestHash())) {
            blockers.add(blocker(BlockerCode.CATALOG_HASH_MISMATCH, "",
                "Inventory belongs to another ORCH-604 catalog"));
        }
        if (!snapshot.sourceRevision().equals(revision)) {
            blockers.add(blocker(BlockerCode.SOURCE_REVISION_MISMATCH, "",
                "Inventory belongs to another source revision"));
        }
        if (snapshot.status() != EvidenceStatus.COMPLETE
                || !snapshot.scanErrors().isEmpty()
                || !snapshot.requestedRoots().containsAll(catalog.requiredScanRoots())
                || !snapshot.scannedRoots().containsAll(catalog.requiredScanRoots())) {
            blockers.add(blocker(BlockerCode.INVENTORY_PARTIAL, "",
                "Inventory is partial or does not cover every required root"));
        }
        Duration age = Duration.between(snapshot.observedAt(), evaluatedAt);
        if (snapshot.observedAt().isAfter(evaluatedAt.plus(MAX_FUTURE_CLOCK_SKEW))
                || age.compareTo(MAX_INVENTORY_AGE) > 0) {
            blockers.add(blocker(BlockerCode.INVENTORY_STALE, "",
                "Inventory is older than 24 hours or future-dated"));
        }
        snapshot.unknownSchemaObjects().forEach(schema -> blockers.add(blocker(
            BlockerCode.UNKNOWN_SCHEMA, "", "Unknown schema object: " + schema)));
        orch603.filter(proof -> proof.status() == Orch603Status.COMPLETED).ifPresent(proof -> {
            if (snapshot.observedAt().plus(MAX_FUTURE_CLOCK_SKEW).isBefore(proof.completedAt())) {
                blockers.add(blocker(BlockerCode.EVIDENCE_ORDER_INVALID, "",
                    "ORCH-604 inventory was captured before ORCH-603 completed"));
            }
        });
        return blockers;
    }

    private List<Blocker> assetBlockers(
        RetirementAsset asset,
        AssetEvidence evidence,
        String revision,
        Instant evaluatedAt
    ) {
        List<Blocker> blockers = new ArrayList<>();
        if (evidence == null) {
            blockers.add(blocker(BlockerCode.ASSET_EVIDENCE_MISSING, asset.id(),
                "No evidence was supplied for this reviewed asset"));
            return blockers;
        }
        String definitionHash = hashing.assetDefinition(asset);
        if (!definitionHash.equals(evidence.definitionHash())) {
            blockers.add(blocker(BlockerCode.ASSET_DEFINITION_HASH_MISMATCH, asset.id(),
                "Evidence is not bound to the current owner/replacement definition"));
        }
        if (!hashing.assetEvidence(evidence).equals(evidence.evidenceHash())) {
            blockers.add(blocker(BlockerCode.ASSET_EVIDENCE_HASH_MISMATCH, asset.id(),
                "Asset evidence hash is invalid"));
        }
        if (!evidence.sourceRevision().equals(revision)) {
            blockers.add(blocker(BlockerCode.SOURCE_REVISION_MISMATCH, asset.id(),
                "Asset evidence belongs to another source revision"));
        }
        if (evidence.status() != EvidenceStatus.COMPLETE
                || evidence.observedAt().isAfter(evaluatedAt.plus(MAX_FUTURE_CLOCK_SKEW))
                || Duration.between(evidence.observedAt(), evaluatedAt)
                    .compareTo(MAX_INVENTORY_AGE) > 0) {
            blockers.add(blocker(BlockerCode.INVENTORY_PARTIAL, asset.id(),
                "Asset evidence is incomplete or stale"));
        }
        if (evidence.schemaStatus() == SchemaStatus.UNKNOWN
                || (asset.kind() == AssetKind.LEGACY_SCHEMA
                    && evidence.schemaStatus() != SchemaStatus.KNOWN)) {
            blockers.add(blocker(BlockerCode.UNKNOWN_SCHEMA, asset.id(),
                "Schema identity or revision is unknown"));
        }
        if (evidence.lifecycleStatus() != LifecycleStatus.CLOSED) {
            blockers.add(blocker(BlockerCode.LIFECYCLE_OPEN, asset.id(),
                "Lifecycle exit condition is not closed"));
        }
        if (evidence.referenceCount() > 0) {
            blockers.add(blocker(BlockerCode.ACTIVE_REFERENCE, asset.id(),
                "At least one source, configuration or schema reference remains"));
        } else if (!evidence.referencesHash()
                .equals(Orch604RetirementHashing.EMPTY_REFERENCE_SET_HASH)) {
            blockers.add(blocker(BlockerCode.UNKNOWN_REFERENCE_STATE, asset.id(),
                "Zero references must be backed by the canonical empty-set hash"));
        }

        validateBackfill(asset, evidence, revision, blockers);

        if (evidence.compatibilityWindow() != WindowStatus.CLOSED) {
            blockers.add(blocker(BlockerCode.COMPATIBILITY_WINDOW_OPEN, asset.id(),
                "Compatibility window is not closed by an approved decision"));
        }
        if (evidence.rollbackWindow() != WindowStatus.CLOSED) {
            blockers.add(blocker(BlockerCode.ROLLBACK_WINDOW_OPEN, asset.id(),
                "Rollback window is not closed by an approved decision"));
        }
        if ((evidence.compatibilityWindow() == WindowStatus.CLOSED
                || evidence.rollbackWindow() == WindowStatus.CLOSED)
                && evidence.closureDecisionReference().isBlank()) {
            blockers.add(blocker(BlockerCode.ROLLBACK_WINDOW_OPEN, asset.id(),
                "Closed windows require an approved decision reference"));
        }
        if (evidence.closureDecidedAt().isAfter(evaluatedAt.plus(MAX_FUTURE_CLOCK_SKEW))
                || evidence.closureDecidedAt()
                    .isAfter(evidence.observedAt().plus(MAX_FUTURE_CLOCK_SKEW))) {
            blockers.add(blocker(BlockerCode.EVIDENCE_ORDER_INVALID, asset.id(),
                "Window closure decision is newer than the evidence it closes"));
        }
        return blockers;
    }

    private void validateBackfill(
        RetirementAsset asset,
        AssetEvidence evidence,
        String revision,
        List<Blocker> blockers
    ) {
        BackfillProof proof = evidence.backfillProof();
        if (!hashing.backfillProof(proof).equals(proof.proofHash())) {
            blockers.add(blocker(BlockerCode.BACKFILL_HASH_MISMATCH, asset.id(),
                "Backfill proof hash is invalid"));
        }
        if (!proof.sourceRevision().equals(revision)) {
            blockers.add(blocker(BlockerCode.SOURCE_REVISION_MISMATCH, asset.id(),
                "Backfill proof belongs to another source revision"));
        }
        if (!asset.requiresBackfillProof()) {
            String expectedScope = "not-required/" + asset.id();
            boolean validNotRequired = proof.status() == BackfillStatus.NOT_REQUIRED
                && proof.scope().equals(expectedScope)
                && proof.runKey().isEmpty()
                && proof.sourceCount() == 0
                && proof.targetCount() == 0
                && proof.failedCount() == 0
                && proof.pendingCount() == 0
                && proof.deadLetterCount() == 0
                && proof.completedAt() == null
                && proof.sourceSetHash().equals(Orch604RetirementHashing.NOT_APPLICABLE_HASH)
                && proof.targetSetHash().equals(Orch604RetirementHashing.NOT_APPLICABLE_HASH)
                && proof.checkpointHash().equals(Orch604RetirementHashing.NOT_APPLICABLE_HASH);
            if (!validNotRequired) {
                blockers.add(blocker(BlockerCode.BACKFILL_PROOF_INCOMPLETE, asset.id(),
                    "NOT_REQUIRED proof must contain only the canonical not-applicable values"));
            }
            return;
        }
        if (!asset.backfillProofScope().equals(proof.scope())) {
            blockers.add(blocker(BlockerCode.BACKFILL_PROOF_REQUIRED, asset.id(),
                "Backfill proof scope does not match the reviewed asset"));
        }
        if (proof.status() != BackfillStatus.VERIFIED || proof.completedAt() == null) {
            blockers.add(blocker(BlockerCode.BACKFILL_PROOF_INCOMPLETE, asset.id(),
                "Backfill proof is not verified and terminal"));
        }
        if (proof.sourceCount() != proof.targetCount()
                || proof.failedCount() != 0
                || proof.pendingCount() != 0
                || proof.deadLetterCount() != 0) {
            blockers.add(blocker(BlockerCode.BACKFILL_COUNT_MISMATCH, asset.id(),
                "Source/target counts differ or unfinished rows remain"));
        }
        if (!proof.sourceSetHash().equals(proof.targetSetHash())) {
            blockers.add(blocker(BlockerCode.BACKFILL_HASH_MISMATCH, asset.id(),
                "Source and canonical target stable-id hashes differ"));
        }
        boolean invalidSourceSetHash = proof.sourceCount() == 0
            ? !proof.sourceSetHash().equals(Orch604RetirementHashing.EMPTY_BACKFILL_SET_HASH)
            : isReservedSentinelHash(proof.sourceSetHash());
        boolean invalidTargetSetHash = proof.targetCount() == 0
            ? !proof.targetSetHash().equals(Orch604RetirementHashing.EMPTY_BACKFILL_SET_HASH)
            : isReservedSentinelHash(proof.targetSetHash());
        boolean invalidCheckpointHash = isReservedSentinelHash(proof.checkpointHash());
        if (invalidSourceSetHash || invalidTargetSetHash || invalidCheckpointHash) {
            blockers.add(blocker(BlockerCode.BACKFILL_HASH_MISMATCH, asset.id(),
                "Verified backfill must use real stable-id and checkpoint hashes"));
        }
        if (proof.completedAt() != null
                && proof.completedAt().isAfter(evidence.observedAt().plus(MAX_FUTURE_CLOCK_SKEW))) {
            blockers.add(blocker(BlockerCode.EVIDENCE_ORDER_INVALID, asset.id(),
                "Backfill completed after the evidence snapshot"));
        }
        if (proof.completedAt() != null
                && evidence.closureDecidedAt().isBefore(proof.completedAt())) {
            blockers.add(blocker(BlockerCode.EVIDENCE_ORDER_INVALID, asset.id(),
                "Rollback/compatibility closure predates verified backfill completion"));
        }
    }

    private boolean isReservedSentinelHash(String value) {
        return value.equals(Orch604RetirementHashing.NOT_APPLICABLE_HASH)
            || value.equals(Orch604RetirementHashing.EMPTY_BACKFILL_SET_HASH)
            || value.equals(Orch604RetirementHashing.EMPTY_REFERENCE_SET_HASH);
    }

    private Blocker blocker(BlockerCode code, String assetId, String detail) {
        return new Blocker(code, assetId, detail);
    }

    private List<Blocker> orderedDistinct(List<Blocker> blockers) {
        return blockers.stream().distinct()
            .sorted(Comparator.comparing((Blocker blocker) -> blocker.code().name())
                .thenComparing(Blocker::assetId)
                .thenComparing(Blocker::detail))
            .toList();
    }
}
