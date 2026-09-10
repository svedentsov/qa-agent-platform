package com.svedentsov.qa.pushquality.evaluatorquality.application;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Project-scoped audit metadata: no original text or token strings stored. Derived hashes remain sensitive metadata. */
public interface PushGoldenIsolationEvidencePort {
    String RETENTION_KIND = "PROJECT_AUDIT_METADATA";

    Mono<PushGoldenIsolationEvidence> find(UUID projectId, String fullContentHash, String algorithmBundleVersion);

    /** Immutable idempotent write, requiring original project/content hash lineage to exist.
     * Metadata survives raw-artifact expiry/deletion; existing immutable revision facts and project lifecycle bound retention. */
    Mono<PushGoldenIsolationEvidence> store(PushGoldenIsolationEvidence evidence);

    /** Checks current historical RUN membership and persists the whole batch and receipt in one transaction. */
    Mono<BackfillReceipt> storeBackfill(BackfillCommand command);

    Flux<Coverage> coverage(UUID projectId, UUID goldenDatasetId, String algorithmBundleVersion, String afterHash, int limit);

    record BackfillCommand(UUID projectId, UUID goldenDatasetId, Instant sourceCutoffAt,
        String idempotencyKeyHash, String requestFingerprint, List<PushGoldenIsolationEvidence> evidence,
        UUID actorUserId, UUID correlationId) {
        public BackfillCommand { evidence = List.copyOf(evidence); }
    }

    record BackfillReceipt(UUID projectId, UUID goldenDatasetId, String confirmation, String retentionKind,
        String algorithmBundleVersion, List<String> matchedHistoricalContentHashes, Instant recordedAt, boolean idempotentReplay,
        String provenanceKind, UUID actorUserId, UUID correlationId) {
        public BackfillReceipt { matchedHistoricalContentHashes = List.copyOf(matchedHistoricalContentHashes); }
    }

    record Coverage(String historicalFullContentHash, boolean covered, String algorithmBundleVersion) {}
}
