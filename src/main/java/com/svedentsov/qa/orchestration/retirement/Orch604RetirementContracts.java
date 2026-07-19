package com.svedentsov.qa.orchestration.retirement;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Immutable, hash-bound evidence contracts for the ORCH-604 preparation gate. */
public final class Orch604RetirementContracts {

    private Orch604RetirementContracts() {
    }

    public enum AssetKind {
        FEATURE_FLAG,
        LEGACY_SCHEMA,
        LEGACY_HELPER,
        SOURCE_BACKFILL_ITEM
    }

    public enum CatalogCompleteness { INCOMPLETE, COMPLETE }

    public enum EvidenceStatus { UNKNOWN, PARTIAL, COMPLETE }

    public enum SchemaStatus { NOT_APPLICABLE, KNOWN, UNKNOWN }

    public enum LifecycleStatus { UNKNOWN, OPEN, CLOSED }

    public enum WindowStatus { UNKNOWN, OPEN, CLOSED }

    public enum BackfillStatus { NOT_REQUIRED, UNKNOWN, PARTIAL, VERIFIED }

    public enum Orch603Status { UNKNOWN, READY_FOR_HUMAN_REVIEW, COMPLETED }

    public enum Verdict { BLOCKED, READY_FOR_HUMAN_REVIEW }

    public enum BlockerCode {
        CATALOG_INCOMPLETE,
        CATALOG_HASH_MISMATCH,
        ORCH_603_EVIDENCE_MISSING,
        ORCH_603_NOT_COMPLETED,
        ORCH_603_EVIDENCE_HASH_MISMATCH,
        ORCH_603_REGISTRY_HASH_MISMATCH,
        INVENTORY_MISSING,
        INVENTORY_PARTIAL,
        INVENTORY_STALE,
        INVENTORY_HASH_MISMATCH,
        SOURCE_REVISION_MISMATCH,
        ASSET_EVIDENCE_MISSING,
        UNKNOWN_ASSET,
        ASSET_DEFINITION_HASH_MISMATCH,
        ASSET_EVIDENCE_HASH_MISMATCH,
        UNKNOWN_SCHEMA,
        LIFECYCLE_OPEN,
        ACTIVE_REFERENCE,
        UNKNOWN_REFERENCE_STATE,
        BACKFILL_PROOF_REQUIRED,
        BACKFILL_PROOF_INCOMPLETE,
        BACKFILL_COUNT_MISMATCH,
        BACKFILL_HASH_MISMATCH,
        COMPATIBILITY_WINDOW_OPEN,
        ROLLBACK_WINDOW_OPEN,
        EVIDENCE_ORDER_INVALID
    }

    public record RetirementAsset(
        String id,
        AssetKind kind,
        String symbol,
        String owner,
        String replacement,
        String exitCondition,
        Set<String> sourcePaths,
        Set<String> referenceTokens,
        Set<String> schemaObjects,
        String backfillProofScope
    ) {
        public RetirementAsset {
            id = requireText(id, "id");
            kind = Objects.requireNonNull(kind, "kind");
            symbol = requireText(symbol, "symbol");
            owner = requireText(owner, "owner");
            replacement = requireText(replacement, "replacement");
            exitCondition = requireText(exitCondition, "exitCondition");
            sourcePaths = immutableTextSet(sourcePaths, "sourcePaths");
            referenceTokens = immutableTextSet(referenceTokens, "referenceTokens");
            schemaObjects = immutableTextSetAllowEmpty(schemaObjects, "schemaObjects");
            backfillProofScope = optionalText(backfillProofScope);
            if (kind == AssetKind.LEGACY_SCHEMA && schemaObjects.isEmpty()) {
                throw new IllegalArgumentException("A legacy schema asset must name its schema objects");
            }
        }

        public boolean requiresBackfillProof() {
            return !backfillProofScope.isEmpty();
        }
    }

    public record RetirementCatalog(
        String version,
        String manifestHash,
        CatalogCompleteness completeness,
        Set<String> blockers,
        Set<String> requiredScanRoots,
        List<RetirementAsset> assets,
        Instant createdAt
    ) {
        public RetirementCatalog {
            version = requireText(version, "version");
            manifestHash = requireHash(manifestHash, "manifestHash");
            completeness = Objects.requireNonNull(completeness, "completeness");
            blockers = immutableTextSetAllowEmpty(blockers, "blockers");
            requiredScanRoots = immutableTextSet(requiredScanRoots, "requiredScanRoots");
            assets = List.copyOf(Objects.requireNonNull(assets, "assets"));
            createdAt = Objects.requireNonNull(createdAt, "createdAt");
            if (assets.isEmpty()) {
                throw new IllegalArgumentException("assets must not be empty");
            }
            if (completeness == CatalogCompleteness.COMPLETE && !blockers.isEmpty()) {
                throw new IllegalArgumentException("A complete catalog cannot contain blockers");
            }
            if (assets.stream().map(RetirementAsset::id).distinct().count() != assets.size()) {
                throw new IllegalArgumentException("ORCH-604 asset ids must be unique");
            }
        }

        public RetirementAsset requireAsset(String assetId) {
            return assets.stream()
                .filter(asset -> asset.id().equals(assetId))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown ORCH-604 asset: " + assetId));
        }
    }

    /**
     * Count and set-hash proof for one migration scope. Source and target hashes are calculated
     * over the same sorted stable legacy identifiers, never over row order.
     */
    public record BackfillProof(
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
        Instant completedAt,
        String proofHash
    ) {
        public BackfillProof {
            scope = requireText(scope, "scope");
            status = Objects.requireNonNull(status, "status");
            sourceRevision = requireText(sourceRevision, "sourceRevision");
            runKey = status == BackfillStatus.NOT_REQUIRED ? optionalText(runKey) : requireText(runKey, "runKey");
            if (sourceCount < 0 || targetCount < 0 || failedCount < 0
                    || pendingCount < 0 || deadLetterCount < 0) {
                throw new IllegalArgumentException("backfill counts must be non-negative");
            }
            sourceSetHash = requireHash(sourceSetHash, "sourceSetHash");
            targetSetHash = requireHash(targetSetHash, "targetSetHash");
            checkpointHash = requireHash(checkpointHash, "checkpointHash");
            if (status == BackfillStatus.VERIFIED && completedAt == null) {
                throw new IllegalArgumentException("verified backfill proof requires completedAt");
            }
            proofHash = requireHash(proofHash, "proofHash");
        }
    }

    /** Evidence for one asset; definitionHash binds owner, replacement and source declarations. */
    public record AssetEvidence(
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
        Instant closureDecidedAt,
        String evidenceHash
    ) {
        public AssetEvidence {
            assetId = requireText(assetId, "assetId");
            definitionHash = requireHash(definitionHash, "definitionHash");
            sourceRevision = requireText(sourceRevision, "sourceRevision");
            observedAt = Objects.requireNonNull(observedAt, "observedAt");
            status = Objects.requireNonNull(status, "status");
            schemaStatus = Objects.requireNonNull(schemaStatus, "schemaStatus");
            lifecycleStatus = Objects.requireNonNull(lifecycleStatus, "lifecycleStatus");
            if (referenceCount < 0) {
                throw new IllegalArgumentException("referenceCount must be non-negative");
            }
            referencesHash = requireHash(referencesHash, "referencesHash");
            backfillProof = Objects.requireNonNull(backfillProof, "backfillProof");
            compatibilityWindow = Objects.requireNonNull(compatibilityWindow, "compatibilityWindow");
            rollbackWindow = Objects.requireNonNull(rollbackWindow, "rollbackWindow");
            closureDecisionReference = optionalText(closureDecisionReference);
            closureDecisionHash = requireHash(closureDecisionHash, "closureDecisionHash");
            closureDecidedAt = Objects.requireNonNull(closureDecidedAt, "closureDecidedAt");
            evidenceHash = requireHash(evidenceHash, "evidenceHash");
        }
    }

    public record InventorySnapshot(
        UUID snapshotId,
        String catalogHash,
        String sourceRevision,
        Instant observedAt,
        EvidenceStatus status,
        Set<String> requestedRoots,
        Set<String> scannedRoots,
        List<AssetEvidence> assets,
        Set<String> unknownSchemaObjects,
        List<String> scanErrors,
        String snapshotHash
    ) {
        public InventorySnapshot {
            snapshotId = Objects.requireNonNull(snapshotId, "snapshotId");
            catalogHash = requireHash(catalogHash, "catalogHash");
            sourceRevision = requireText(sourceRevision, "sourceRevision");
            observedAt = Objects.requireNonNull(observedAt, "observedAt");
            status = Objects.requireNonNull(status, "status");
            requestedRoots = immutableTextSet(requestedRoots, "requestedRoots");
            scannedRoots = immutableTextSetAllowEmpty(scannedRoots, "scannedRoots");
            assets = List.copyOf(Objects.requireNonNull(assets, "assets"));
            unknownSchemaObjects = immutableTextSetAllowEmpty(
                unknownSchemaObjects, "unknownSchemaObjects");
            scanErrors = List.copyOf(Objects.requireNonNull(scanErrors, "scanErrors"));
            snapshotHash = requireHash(snapshotHash, "snapshotHash");
            if (assets.stream().map(AssetEvidence::assetId).distinct().count() != assets.size()) {
                throw new IllegalArgumentException("Inventory asset ids must be unique");
            }
        }
    }

    /** Explicit post-review completion proof; READY_FOR_HUMAN_REVIEW is deliberately insufficient. */
    public record Orch603CompletionEvidence(
        UUID evidenceId,
        Orch603Status status,
        String sourceRevision,
        String registryHash,
        String assessmentHash,
        String completionDecisionReference,
        String completionDecisionHash,
        Instant completedAt,
        String evidenceHash
    ) {
        public Orch603CompletionEvidence {
            evidenceId = Objects.requireNonNull(evidenceId, "evidenceId");
            status = Objects.requireNonNull(status, "status");
            sourceRevision = requireText(sourceRevision, "sourceRevision");
            registryHash = requireHash(registryHash, "registryHash");
            assessmentHash = requireHash(assessmentHash, "assessmentHash");
            completionDecisionReference = optionalText(completionDecisionReference);
            completionDecisionHash = requireHash(completionDecisionHash, "completionDecisionHash");
            completedAt = Objects.requireNonNull(completedAt, "completedAt");
            evidenceHash = requireHash(evidenceHash, "evidenceHash");
        }
    }

    public record Blocker(BlockerCode code, String assetId, String detail) {
        public Blocker {
            code = Objects.requireNonNull(code, "code");
            assetId = optionalText(assetId);
            detail = requireText(detail, "detail");
        }
    }

    public record AssetAssessment(String assetId, Verdict verdict, List<Blocker> blockers) {
        public AssetAssessment {
            assetId = requireText(assetId, "assetId");
            verdict = Objects.requireNonNull(verdict, "verdict");
            blockers = List.copyOf(Objects.requireNonNull(blockers, "blockers"));
            if (verdict == Verdict.READY_FOR_HUMAN_REVIEW && !blockers.isEmpty()) {
                throw new IllegalArgumentException("A ready asset cannot contain blockers");
            }
        }
    }

    public record RetirementAssessment(
        UUID assessmentId,
        String catalogHash,
        String sourceRevision,
        Instant evaluatedAt,
        Verdict verdict,
        List<Blocker> blockers,
        Map<String, AssetAssessment> assets,
        String assessmentHash
    ) {
        public RetirementAssessment {
            assessmentId = Objects.requireNonNull(assessmentId, "assessmentId");
            catalogHash = requireHash(catalogHash, "catalogHash");
            sourceRevision = requireText(sourceRevision, "sourceRevision");
            evaluatedAt = Objects.requireNonNull(evaluatedAt, "evaluatedAt");
            verdict = Objects.requireNonNull(verdict, "verdict");
            blockers = List.copyOf(Objects.requireNonNull(blockers, "blockers"));
            assets = java.util.Collections.unmodifiableMap(
                new java.util.TreeMap<>(Objects.requireNonNull(assets, "assets")));
            assessmentHash = requireHash(assessmentHash, "assessmentHash");
            if (verdict == Verdict.READY_FOR_HUMAN_REVIEW && !blockers.isEmpty()) {
                throw new IllegalArgumentException("A ready assessment cannot contain blockers");
            }
        }
    }

    static String requireHash(String value, String name) {
        String normalized = requireText(value, name).toLowerCase(java.util.Locale.ROOT);
        if (!normalized.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(name + " must be a SHA-256 hash");
        }
        return normalized;
    }

    static String requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value.trim();
    }

    static String optionalText(String value) {
        return value == null ? "" : value.trim();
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
        values.forEach(value -> copy.add(requireText(value, name)));
        return java.util.Collections.unmodifiableSet(copy);
    }
}
