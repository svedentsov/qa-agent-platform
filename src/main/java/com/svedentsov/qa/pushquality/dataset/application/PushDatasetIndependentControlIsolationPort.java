package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.databind.JsonNode;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;
import java.util.function.Supplier;

/** Persistence boundary for standalone, server-derived HELD_OUT receipts. */
public interface PushDatasetIndependentControlIsolationPort {

    record RevisionScope(
        UUID projectId,
        UUID datasetId,
        UUID revisionId,
        long revisionNumber,
        long datasetRevision,
        String datasetPurpose,
        String revisionPurpose,
        int revisionItemCount,
        String contentSha256,
        UUID sourceReadyManifestId,
        String sourceReadyManifestSha256,
        String manifestPurpose,
        long manifestRevision,
        String manifestSha256,
        int manifestItemCount,
        String targetEvaluatorCode,
        UUID anchorEvaluatorVersionId,
        Instant manifestPublishedAt
    ) { }

    record ReviewedItem(
        UUID itemId,
        int ordinal,
        long itemRevision,
        UUID sourceItemVersionId,
        String finalLabelStatus,
        String labelStatus,
        String reviewState,
        String adjudicationState,
        String inputSha256,
        String oracleSha256,
        String manifestInputSha256,
        String manifestOracleSha256,
        JsonNode sourceInputSnapshot,
        String labeledBy,
        String reviewedBy,
        String adjudicatedBy,
        boolean exactSourceLineage
    ) { }

    record Receipt(
        UUID id,
        UUID projectId,
        UUID datasetId,
        UUID revisionId,
        String contentSha256,
        UUID sourceReadyManifestId,
        String sourceReadyManifestSha256,
        UUID profilePublicationId,
        String evaluatorCode,
        UUID evaluatorVersionId,
        int evaluatorVersionNumber,
        String bindingSha256,
        JsonNode bindingSnapshot,
        Instant sourceCutoffAt,
        String referenceScopeSha256,
        int referenceCount,
        int comparableReferenceCount,
        int reviewedItemCount,
        String actorSeparationSha256,
        String evidenceSha256,
        JsonNode auditEvidence,
        String status,
        String idempotencyKeyHash,
        String requestFingerprint,
        String issuedBy,
        Instant issuedAt,
        boolean idempotentReplay
    ) {
        public Receipt replayed() {
            return new Receipt(id, projectId, datasetId, revisionId,
                contentSha256, sourceReadyManifestId,
                sourceReadyManifestSha256, profilePublicationId,
                evaluatorCode, evaluatorVersionId, evaluatorVersionNumber,
                bindingSha256, bindingSnapshot, sourceCutoffAt,
                referenceScopeSha256,
                referenceCount, comparableReferenceCount, reviewedItemCount,
                actorSeparationSha256, evidenceSha256, auditEvidence, status,
                idempotencyKeyHash, requestFingerprint, issuedBy, issuedAt,
                true);
        }
    }

    record Seal(
        UUID id,
        UUID projectId,
        UUID datasetId,
        UUID revisionId,
        String contentSha256,
        UUID sourceReadyManifestId,
        String sourceReadyManifestSha256,
        UUID profilePublicationId,
        String evaluatorCode,
        UUID evaluatorVersionId,
        int evaluatorVersionNumber,
        String bindingCanonicalJson,
        String bindingSha256,
        Instant sourceCutoffAt,
        String referenceScopeSha256,
        int referenceCount,
        int comparableReferenceCount,
        int reviewedItemCount,
        String actorSeparationSha256,
        String evidenceSha256,
        String auditEvidenceJson,
        String auditEvidenceCanonicalJson,
        String idempotencyKeyHash,
        String requestFingerprint,
        String issuedBy,
        Instant issuedAt
    ) { }

    <T> Mono<T> inProjectIsolationTransaction(
        UUID projectId,
        Supplier<Mono<T>> work
    );

    Mono<Instant> transactionCutoff();

    Mono<RevisionScope> findTemporalRevisionScope(
        UUID projectId,
        UUID datasetId,
        UUID revisionId
    );

    Flux<ReviewedItem> listReviewedItems(
        UUID projectId,
        UUID datasetId,
        UUID revisionId,
        UUID manifestId
    );

    Mono<Receipt> findByScope(
        UUID projectId,
        UUID datasetId,
        UUID revisionId
    );

    Mono<Receipt> findByIdempotencyKey(
        UUID projectId,
        String issuedBy,
        String idempotencyKeyHash
    );

    Mono<Receipt> seal(Seal command);
}
