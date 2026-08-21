package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface PushGoldenCorpusPort {

    record ImportProgram(
        UUID id,
        UUID projectId,
        String status,
        Instant sourceCutoffAt,
        int initialTarget,
        int maximumTarget,
        long aggregateRevision
    ) {
    }

    record OverlapReference(
        String scope,
        String candidateKey,
        String contentSha256,
        UUID sourceRunId,
        UUID goldenProgramId,
        UUID goldenSourceItemId,
        String encryptedArtifactLocator,
        NormalizedContent inlineContent
    ) {
    }

    record ImportSourceItem(
        UUID id,
        int ordinal,
        String sourceKey,
        Instant sourceCreatedAt,
        String encryptedArtifactLocator,
        String contentSha256,
        String normalizedSha256,
        JsonNode sliceCodes,
        boolean nearReviewRequired
    ) {
    }

    record NearMatchCandidate(
        UUID id,
        UUID sourceItemId,
        String candidateScope,
        String candidateKey,
        String candidateHash,
        double similarity
    ) {
    }

    record ImportCorpus(
        UUID id,
        UUID eventId,
        UUID programId,
        UUID projectId,
        long expectedProgramRevision,
        String artifactName,
        String artifactSha256,
        long artifactSizeBytes,
        Instant sourceCreatedAt,
        String requestFingerprint,
        String idempotencyKeyHash,
        String actorId,
        UUID correlationId,
        Instant importedAt,
        JsonNode importManifest,
        List<ImportSourceItem> items,
        List<NearMatchCandidate> nearMatches
    ) {
        public ImportCorpus {
            items = List.copyOf(items);
            nearMatches = List.copyOf(nearMatches);
        }
    }

    record CorpusImportReceipt(
        UUID id,
        UUID programId,
        UUID projectId,
        String status,
        String artifactSha256,
        int rowCount,
        int eligibleCount,
        int pendingNearSourceCount,
        int nearCandidateCount,
        String importManifestHash,
        long programRevision,
        Instant importedAt,
        boolean idempotentReplay
    ) {
        public CorpusImportReceipt replayed() {
            return new CorpusImportReceipt(
                id, programId, projectId, status, artifactSha256,
                rowCount, eligibleCount, pendingNearSourceCount,
                nearCandidateCount, importManifestHash, programRevision,
                importedAt, true
            );
        }
    }

    record OverlapCandidate(
        UUID id,
        UUID programId,
        UUID sourceItemId,
        int sourceOrdinal,
        String sourceKey,
        String candidateScope,
        String candidateKey,
        String candidateHash,
        double similarity,
        String status,
        long aggregateRevision,
        Instant createdAt
    ) {
    }

    record ReviewNearMatch(
        UUID reviewId,
        UUID eventId,
        UUID projectId,
        UUID programId,
        UUID candidateId,
        long expectedCandidateRevision,
        String decision,
        String rationale,
        JsonNode reviewSnapshot,
        String requestFingerprint,
        String actorId,
        UUID correlationId,
        Instant reviewedAt
    ) {
    }

    record NearMatchDecision(
        UUID candidateId,
        UUID sourceItemId,
        String decision,
        String sourceEligibilityStatus,
        int remainingCandidatesForSource,
        int remainingSourcesForProgram,
        long candidateRevision,
        long programRevision,
        Instant reviewedAt,
        boolean idempotentReplay
    ) {
        public NearMatchDecision replayed() {
            return new NearMatchDecision(
                candidateId, sourceItemId, decision,
                sourceEligibilityStatus, remainingCandidatesForSource,
                remainingSourcesForProgram, candidateRevision,
                programRevision, reviewedAt, true
            );
        }
    }

    record AttestCorpus(
        UUID id,
        UUID projectId,
        UUID programId,
        long expectedProgramRevision,
        String targetStatus,
        String reasonCode,
        String rationale,
        JsonNode evidence,
        String requestFingerprint,
        String idempotencyKeyHash,
        String actorId,
        UUID actorUserId,
        UUID correlationId,
        Instant occurredAt
    ) {
    }

    record CorpusAttestation(
        UUID id,
        UUID programId,
        UUID projectId,
        long eventSequence,
        String targetStatus,
        String reasonCode,
        String evidenceHash,
        long programRevision,
        Instant occurredAt,
        boolean idempotentReplay
    ) {
        public CorpusAttestation replayed() {
            return new CorpusAttestation(
                id, programId, projectId, eventSequence, targetStatus,
                reasonCode, evidenceHash, programRevision, occurredAt, true
            );
        }
    }

    record FreezeCorpus(
        UUID eventId,
        UUID projectId,
        UUID programId,
        long expectedProgramRevision,
        String requestFingerprint,
        String idempotencyKeyHash,
        String actorId,
        UUID actorUserId,
        UUID correlationId,
        Instant occurredAt
    ) {
    }

    record FrozenCorpus(
        UUID programId,
        UUID projectId,
        String status,
        String sourceManifestHash,
        int sourceItemCount,
        String contaminationStatus,
        UUID contaminationAttestationId,
        long programRevision,
        Instant frozenAt,
        boolean idempotentReplay
    ) {
        public FrozenCorpus replayed() {
            return new FrozenCorpus(
                programId, projectId, status, sourceManifestHash,
                sourceItemCount, contaminationStatus,
                contaminationAttestationId, programRevision, frozenAt, true
            );
        }
    }

    Mono<ImportProgram> findImportProgram(UUID projectId, UUID programId);

    Flux<OverlapReference> listOverlapReferences(
        UUID projectId,
        UUID programId,
        Instant cutoff
    );

    Mono<CorpusImportReceipt> importCorpus(ImportCorpus command);

    Flux<OverlapCandidate> listOverlapCandidates(
        UUID projectId,
        UUID programId,
        boolean pendingOnly
    );

    Mono<NearMatchDecision> reviewNearMatch(ReviewNearMatch command);

    Mono<CorpusAttestation> attestCorpus(AttestCorpus command);

    Mono<FrozenCorpus> freezeCorpus(FreezeCorpus command);
}
