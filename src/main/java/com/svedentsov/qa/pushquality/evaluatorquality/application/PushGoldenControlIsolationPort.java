package com.svedentsov.qa.pushquality.evaluatorquality.application;

import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;
import java.util.function.Supplier;

/** Persistence for server-computed, immutable control isolation proofs. */
public interface PushGoldenControlIsolationPort {
    record Receipt(
        UUID id, UUID projectId, UUID goldenDatasetId, UUID candidateId,
        UUID controlDatasetId, UUID controlRevisionId,
        String controlContentHash, String bindingHash, String referenceScopeHash,
        String evidenceHash, String requestHash, String status,
        Instant auditedAt, boolean idempotentReplay
    ) {
        public Receipt replayed() {
            return new Receipt(id, projectId, goldenDatasetId, candidateId,
                controlDatasetId, controlRevisionId, controlContentHash,
                bindingHash, referenceScopeHash, evidenceHash, requestHash,
                status, auditedAt, true);
        }
    }

    record Seal(
        UUID id, UUID projectId, UUID goldenDatasetId, UUID candidateId,
        String evaluatorCode, UUID anchorEvaluatorVersionId,
        UUID controlDatasetId, UUID controlRevisionId, String controlContentHash,
        int itemCount, String bindingCanonicalJson, String bindingHash,
        String evidenceCanonicalJson, String evidenceHash,
        String referenceScopeHash, String requestHash, String idempotencyKeyHash,
        String actor, Instant auditedAt
    ) { }

    <T> Mono<T> inProjectIsolationTransaction(UUID projectId, Supplier<Mono<T>> work);

    Mono<Receipt> find(UUID projectId, UUID controlRevisionId);

    Mono<Receipt> seal(Seal command);
}
