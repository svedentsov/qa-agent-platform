package com.svedentsov.qa.orchestration.retirement;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import static com.svedentsov.qa.orchestration.retirement.Orch604RetirementContracts.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Orch604RetirementGateTest {

    private static final String REVISION = "source-revision-orch-604";
    private static final Instant NOW = Instant.parse("2026-07-12T12:00:00Z");
    private static final Orch604RetirementHashing HASHING = new Orch604RetirementHashing();

    @Test
    void completeProofCanOnlyRequestHumanReview() {
        RetirementCatalog catalog = Orch604RetirementInventory.current();

        RetirementAssessment assessment = new Orch604RetirementGate().assess(
            catalog,
            Optional.of(orch603(Orch603Status.COMPLETED, REVISION)),
            Optional.of(inventory(catalog, NOW.minusSeconds(60), EvidenceStatus.COMPLETE,
                this::completeEvidence, Set.of(), List.of(), catalog.requiredScanRoots())),
            REVISION,
            NOW);

        assertEquals(Verdict.READY_FOR_HUMAN_REVIEW, assessment.verdict());
        assertTrue(assessment.blockers().isEmpty());
    }

    @Test
    void currentStateRemainsBlockedWithoutFabricatedPrerequisiteEvidence() {
        RetirementCatalog catalog = Orch604RetirementInventory.current();

        RetirementAssessment assessment = new Orch604RetirementGate().assess(
            catalog, Optional.empty(), Optional.empty(), REVISION, NOW);

        assertEquals(Verdict.BLOCKED, assessment.verdict());
        assertHas(assessment, BlockerCode.ORCH_603_EVIDENCE_MISSING);
        assertHas(assessment, BlockerCode.INVENTORY_MISSING);
    }

    @Test
    void orch603ReadyForReviewIsNotCompletion() {
        RetirementCatalog catalog = Orch604RetirementInventory.current();
        RetirementAssessment assessment = new Orch604RetirementGate().assess(
            catalog,
            Optional.of(orch603(Orch603Status.READY_FOR_HUMAN_REVIEW, REVISION)),
            Optional.of(completeInventory(catalog)),
            REVISION,
            NOW);

        assertEquals(Verdict.BLOCKED, assessment.verdict());
        assertHas(assessment, BlockerCode.ORCH_603_NOT_COMPLETED);
    }

    @Test
    void prerequisiteMustBelongToTheSameSourceRevision() {
        RetirementCatalog catalog = Orch604RetirementInventory.current();
        RetirementAssessment assessment = new Orch604RetirementGate().assess(
            catalog,
            Optional.of(orch603(Orch603Status.COMPLETED, "older-source-revision")),
            Optional.of(completeInventory(catalog)),
            REVISION,
            NOW);

        assertEquals(Verdict.BLOCKED, assessment.verdict());
        assertHas(assessment, BlockerCode.SOURCE_REVISION_MISMATCH);
    }

    @Test
    void prerequisiteMustBelongToTheCurrentLegacyRegistry() {
        RetirementCatalog catalog = Orch604RetirementInventory.current();
        RetirementAssessment assessment = new Orch604RetirementGate().assess(
            catalog,
            Optional.of(orch603(
                Orch603Status.COMPLETED,
                REVISION,
                HASHING.sha256("stale-or-invented-orch-603-registry"))),
            Optional.of(completeInventory(catalog)),
            REVISION,
            NOW);

        assertEquals(Verdict.BLOCKED, assessment.verdict());
        assertHas(assessment, BlockerCode.ORCH_603_REGISTRY_HASH_MISMATCH);
    }

    @Test
    void staleInventoryBlocksReview() {
        RetirementCatalog catalog = Orch604RetirementInventory.current();
        InventorySnapshot stale = inventory(
            catalog, NOW.minus(Duration.ofHours(25)), EvidenceStatus.COMPLETE,
            asset -> completeEvidence(asset, NOW.minus(Duration.ofHours(25))),
            Set.of(), List.of(), catalog.requiredScanRoots());

        RetirementAssessment assessment = assess(catalog, stale);

        assertEquals(Verdict.BLOCKED, assessment.verdict());
        assertHas(assessment, BlockerCode.INVENTORY_STALE);
    }

    @Test
    void partialInventoryBlocksReview() {
        RetirementCatalog catalog = Orch604RetirementInventory.current();
        InventorySnapshot partial = inventory(
            catalog, NOW.minusSeconds(60), EvidenceStatus.PARTIAL,
            this::completeEvidence, Set.of(), List.of("scan interrupted"), Set.of("src/main/java"));

        RetirementAssessment assessment = assess(catalog, partial);

        assertEquals(Verdict.BLOCKED, assessment.verdict());
        assertHas(assessment, BlockerCode.INVENTORY_PARTIAL);
    }

    @Test
    void unknownSchemaBlocksReview() {
        RetirementCatalog catalog = Orch604RetirementInventory.current();
        String target = catalog.assets().stream()
            .filter(asset -> asset.kind() == AssetKind.LEGACY_SCHEMA)
            .findFirst().orElseThrow().id();
        InventorySnapshot unknown = inventory(
            catalog, NOW.minusSeconds(60), EvidenceStatus.COMPLETE,
            asset -> asset.id().equals(target)
                ? evidence(asset, NOW.minusSeconds(60), EvidenceStatus.COMPLETE,
                    SchemaStatus.UNKNOWN, LifecycleStatus.CLOSED, 0,
                    Orch604RetirementHashing.EMPTY_REFERENCE_SET_HASH,
                    proof(asset, BackfillStatus.VERIFIED, true),
                    WindowStatus.CLOSED, WindowStatus.CLOSED)
                : completeEvidence(asset),
            Set.of("public.unreviewed_legacy_table"), List.of(), catalog.requiredScanRoots());

        RetirementAssessment assessment = assess(catalog, unknown);

        assertEquals(Verdict.BLOCKED, assessment.verdict());
        assertHas(assessment, BlockerCode.UNKNOWN_SCHEMA);
    }

    @Test
    void incompleteBackfillCountAndHashBlockReview() {
        RetirementCatalog catalog = Orch604RetirementInventory.current();
        String target = catalog.assets().stream()
            .filter(RetirementAsset::requiresBackfillProof)
            .findFirst().orElseThrow().id();
        InventorySnapshot incomplete = inventory(
            catalog, NOW.minusSeconds(60), EvidenceStatus.COMPLETE,
            asset -> asset.id().equals(target)
                ? evidence(asset, NOW.minusSeconds(60), EvidenceStatus.COMPLETE,
                    schemaStatus(asset), LifecycleStatus.CLOSED, 0,
                    Orch604RetirementHashing.EMPTY_REFERENCE_SET_HASH,
                    proof(asset, BackfillStatus.PARTIAL, false),
                    WindowStatus.CLOSED, WindowStatus.CLOSED)
                : completeEvidence(asset),
            Set.of(), List.of(), catalog.requiredScanRoots());

        RetirementAssessment assessment = assess(catalog, incomplete);

        assertEquals(Verdict.BLOCKED, assessment.verdict());
        assertHas(assessment, BlockerCode.BACKFILL_PROOF_INCOMPLETE);
        assertHas(assessment, BlockerCode.BACKFILL_COUNT_MISMATCH);
        assertHas(assessment, BlockerCode.BACKFILL_HASH_MISMATCH);
    }

    @Test
    void openRollbackWindowBlocksReview() {
        RetirementCatalog catalog = Orch604RetirementInventory.current();
        String target = catalog.assets().getFirst().id();
        InventorySnapshot openRollback = inventory(
            catalog, NOW.minusSeconds(60), EvidenceStatus.COMPLETE,
            asset -> asset.id().equals(target)
                ? evidence(asset, NOW.minusSeconds(60), EvidenceStatus.COMPLETE,
                    schemaStatus(asset), LifecycleStatus.CLOSED, 0,
                    Orch604RetirementHashing.EMPTY_REFERENCE_SET_HASH,
                    completeProof(asset), WindowStatus.CLOSED, WindowStatus.OPEN)
                : completeEvidence(asset),
            Set.of(), List.of(), catalog.requiredScanRoots());

        RetirementAssessment assessment = assess(catalog, openRollback);

        assertEquals(Verdict.BLOCKED, assessment.verdict());
        assertHas(assessment, BlockerCode.ROLLBACK_WINDOW_OPEN);
    }

    @Test
    void anyRemainingReferenceBlocksReview() {
        RetirementCatalog catalog = Orch604RetirementInventory.current();
        String target = catalog.assets().getFirst().id();
        InventorySnapshot referenced = inventory(
            catalog, NOW.minusSeconds(60), EvidenceStatus.COMPLETE,
            asset -> asset.id().equals(target)
                ? evidence(asset, NOW.minusSeconds(60), EvidenceStatus.COMPLETE,
                    schemaStatus(asset), LifecycleStatus.CLOSED, 1,
                    HASHING.sha256("one-reference"), completeProof(asset),
                    WindowStatus.CLOSED, WindowStatus.CLOSED)
                : completeEvidence(asset),
            Set.of(), List.of(), catalog.requiredScanRoots());

        RetirementAssessment assessment = assess(catalog, referenced);

        assertEquals(Verdict.BLOCKED, assessment.verdict());
        assertHas(assessment, BlockerCode.ACTIVE_REFERENCE);
    }

    @Test
    void notRequiredProofCannotHideCountsOrOperationalState() {
        RetirementCatalog catalog = Orch604RetirementInventory.current();
        String target = catalog.assets().stream()
            .filter(asset -> !asset.requiresBackfillProof())
            .findFirst().orElseThrow().id();
        InventorySnapshot malformed = inventory(
            catalog, NOW.minusSeconds(60), EvidenceStatus.COMPLETE,
            asset -> asset.id().equals(target)
                ? evidence(asset, NOW.minusSeconds(60), EvidenceStatus.COMPLETE,
                    schemaStatus(asset), LifecycleStatus.CLOSED, 0,
                    Orch604RetirementHashing.EMPTY_REFERENCE_SET_HASH,
                    malformedNotRequiredProof(asset),
                    WindowStatus.CLOSED, WindowStatus.CLOSED)
                : completeEvidence(asset),
            Set.of(), List.of(), catalog.requiredScanRoots());

        RetirementAssessment assessment = assess(catalog, malformed);

        assertEquals(Verdict.BLOCKED, assessment.verdict());
        assertHas(assessment, BlockerCode.BACKFILL_PROOF_INCOMPLETE);
    }

    @Test
    void verifiedBackfillCannotUseReservedSentinelAsCheckpoint() {
        RetirementCatalog catalog = Orch604RetirementInventory.current();
        String target = catalog.assets().stream()
            .filter(RetirementAsset::requiresBackfillProof)
            .findFirst().orElseThrow().id();
        for (String sentinel : List.of(
            Orch604RetirementHashing.EMPTY_BACKFILL_SET_HASH,
            Orch604RetirementHashing.EMPTY_REFERENCE_SET_HASH
        )) {
            InventorySnapshot malformed = inventory(
                catalog, NOW.minusSeconds(60), EvidenceStatus.COMPLETE,
                asset -> asset.id().equals(target)
                    ? evidence(asset, NOW.minusSeconds(60), EvidenceStatus.COMPLETE,
                        schemaStatus(asset), LifecycleStatus.CLOSED, 0,
                        Orch604RetirementHashing.EMPTY_REFERENCE_SET_HASH,
                        proofWithCheckpoint(asset, sentinel),
                        WindowStatus.CLOSED, WindowStatus.CLOSED)
                    : completeEvidence(asset),
                Set.of(), List.of(), catalog.requiredScanRoots());

            RetirementAssessment assessment = assess(catalog, malformed);

            assertEquals(Verdict.BLOCKED, assessment.verdict());
            assertHas(assessment, BlockerCode.BACKFILL_HASH_MISMATCH);
        }
    }

    private RetirementAssessment assess(RetirementCatalog catalog, InventorySnapshot inventory) {
        return new Orch604RetirementGate().assess(
            catalog,
            Optional.of(orch603(Orch603Status.COMPLETED, REVISION)),
            Optional.of(inventory),
            REVISION,
            NOW);
    }

    private InventorySnapshot completeInventory(RetirementCatalog catalog) {
        return inventory(catalog, NOW.minusSeconds(60), EvidenceStatus.COMPLETE,
            this::completeEvidence, Set.of(), List.of(), catalog.requiredScanRoots());
    }

    private InventorySnapshot inventory(
        RetirementCatalog catalog,
        Instant observedAt,
        EvidenceStatus status,
        Function<RetirementAsset, AssetEvidence> evidenceFactory,
        Set<String> unknownSchemas,
        List<String> scanErrors,
        Set<String> scannedRoots
    ) {
        UUID id = UUID.randomUUID();
        List<AssetEvidence> evidence = catalog.assets().stream().map(evidenceFactory).toList();
        String hash = HASHING.inventorySnapshot(
            id, catalog.manifestHash(), REVISION, observedAt, status,
            catalog.requiredScanRoots(), scannedRoots, evidence, unknownSchemas, scanErrors);
        return new InventorySnapshot(
            id, catalog.manifestHash(), REVISION, observedAt, status,
            catalog.requiredScanRoots(), scannedRoots, evidence, unknownSchemas, scanErrors, hash);
    }

    private AssetEvidence completeEvidence(RetirementAsset asset) {
        return completeEvidence(asset, NOW.minusSeconds(60));
    }

    private AssetEvidence completeEvidence(RetirementAsset asset, Instant observedAt) {
        return evidence(
            asset, observedAt, EvidenceStatus.COMPLETE, schemaStatus(asset),
            LifecycleStatus.CLOSED, 0, Orch604RetirementHashing.EMPTY_REFERENCE_SET_HASH,
            completeProof(asset), WindowStatus.CLOSED, WindowStatus.CLOSED);
    }

    private AssetEvidence evidence(
        RetirementAsset asset,
        Instant observedAt,
        EvidenceStatus status,
        SchemaStatus schemaStatus,
        LifecycleStatus lifecycle,
        long references,
        String referencesHash,
        BackfillProof proof,
        WindowStatus compatibility,
        WindowStatus rollback
    ) {
        String definitionHash = HASHING.assetDefinition(asset);
        String decisionHash = HASHING.sha256("approved-asset-closure");
        String evidenceHash = HASHING.assetEvidence(
            asset.id(), definitionHash, REVISION, observedAt, status, schemaStatus,
            lifecycle, references, referencesHash, proof, compatibility, rollback,
            "change/orch-604", decisionHash, NOW.minusSeconds(120));
        return new AssetEvidence(
            asset.id(), definitionHash, REVISION, observedAt, status, schemaStatus,
            lifecycle, references, referencesHash, proof, compatibility, rollback,
            "change/orch-604", decisionHash, NOW.minusSeconds(120), evidenceHash);
    }

    private BackfillProof completeProof(RetirementAsset asset) {
        return proof(asset,
            asset.requiresBackfillProof() ? BackfillStatus.VERIFIED : BackfillStatus.NOT_REQUIRED,
            true);
    }

    private BackfillProof proof(
        RetirementAsset asset,
        BackfillStatus status,
        boolean matching
    ) {
        String scope = asset.requiresBackfillProof()
            ? asset.backfillProofScope()
            : "not-required/" + asset.id();
        long source = status == BackfillStatus.NOT_REQUIRED ? 0 : 7;
        long target = status == BackfillStatus.NOT_REQUIRED ? 0 : matching ? 7 : 6;
        long pending = status == BackfillStatus.NOT_REQUIRED || matching ? 0 : 1;
        String sourceHash = status == BackfillStatus.NOT_REQUIRED
            ? Orch604RetirementHashing.NOT_APPLICABLE_HASH
            : HASHING.sha256("stable-source-ids");
        String targetHash = status == BackfillStatus.NOT_REQUIRED
            ? Orch604RetirementHashing.NOT_APPLICABLE_HASH
            : matching ? sourceHash : HASHING.sha256("partial-target-ids");
        String checkpointHash = status == BackfillStatus.NOT_REQUIRED
            ? Orch604RetirementHashing.NOT_APPLICABLE_HASH
            : HASHING.sha256("checkpoint");
        Instant completedAt = status == BackfillStatus.VERIFIED ? NOW.minusSeconds(180) : null;
        String proofHash = HASHING.backfillProof(
            scope, status, REVISION, status == BackfillStatus.NOT_REQUIRED ? "" : "run/orch-604",
            source, target, 0, pending, 0, sourceHash, targetHash,
            checkpointHash, completedAt);
        return new BackfillProof(
            scope, status, REVISION, status == BackfillStatus.NOT_REQUIRED ? "" : "run/orch-604",
            source, target, 0, pending, 0, sourceHash, targetHash,
            checkpointHash, completedAt, proofHash);
    }

    private BackfillProof malformedNotRequiredProof(RetirementAsset asset) {
        String scope = "not-required/" + asset.id();
        String arbitrary = HASHING.sha256("not-really-not-required");
        String proofHash = HASHING.backfillProof(
            scope, BackfillStatus.NOT_REQUIRED, REVISION, "", 1, 1, 0, 0, 0,
            arbitrary, arbitrary, arbitrary, null);
        return new BackfillProof(
            scope, BackfillStatus.NOT_REQUIRED, REVISION, "", 1, 1, 0, 0, 0,
            arbitrary, arbitrary, arbitrary, null, proofHash);
    }

    private BackfillProof proofWithCheckpoint(RetirementAsset asset, String checkpointHash) {
        String stableIds = HASHING.sha256("stable-source-ids");
        Instant completedAt = NOW.minusSeconds(180);
        String proofHash = HASHING.backfillProof(
            asset.backfillProofScope(), BackfillStatus.VERIFIED, REVISION, "run/orch-604",
            7, 7, 0, 0, 0, stableIds, stableIds, checkpointHash, completedAt);
        return new BackfillProof(
            asset.backfillProofScope(), BackfillStatus.VERIFIED, REVISION, "run/orch-604",
            7, 7, 0, 0, 0, stableIds, stableIds, checkpointHash, completedAt, proofHash);
    }

    private Orch603CompletionEvidence orch603(Orch603Status status, String revision) {
        return orch603(status, revision, LegacyEntrypointRegistry.current().manifestHash());
    }

    private Orch603CompletionEvidence orch603(
        Orch603Status status,
        String revision,
        String registryHash
    ) {
        UUID id = UUID.randomUUID();
        String assessmentHash = HASHING.sha256("orch-603-assessment");
        String decisionHash = HASHING.sha256("orch-603-approved-completion");
        String evidenceHash = HASHING.orch603Completion(
            id, status, revision, registryHash, assessmentHash,
            "change/orch-603", decisionHash, NOW.minus(Duration.ofDays(1)));
        return new Orch603CompletionEvidence(
            id, status, revision, registryHash, assessmentHash,
            "change/orch-603", decisionHash, NOW.minus(Duration.ofDays(1)), evidenceHash);
    }

    private SchemaStatus schemaStatus(RetirementAsset asset) {
        return asset.kind() == AssetKind.LEGACY_SCHEMA
            ? SchemaStatus.KNOWN
            : SchemaStatus.NOT_APPLICABLE;
    }

    private void assertHas(RetirementAssessment assessment, BlockerCode code) {
        assertTrue(assessment.blockers().stream().anyMatch(blocker -> blocker.code() == code),
            () -> "Expected blocker " + code + " but got " + assessment.blockers());
    }
}
