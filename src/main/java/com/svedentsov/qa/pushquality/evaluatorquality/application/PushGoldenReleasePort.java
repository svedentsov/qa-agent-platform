package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.svedentsov.qa.pushquality.domain
    .PushIngestionContracts.NormalizedContent;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface PushGoldenReleasePort {

    record ReleaseContext(
        UUID programId,
        UUID projectId,
        String status,
        long aggregateRevision,
        int evaluatorCount,
        int participantCount,
        int riskDecisionCount,
        int sourceItemCount,
        int pendingNearDuplicateCount,
        String overlapStatus,
        String contaminationStatus,
        UUID contaminationAttestationId,
        String contaminationAttestationStatus,
        int selectedItemCount,
        String registryHash,
        String sourceManifestHash,
        UUID profilePublicationId,
        UUID profileId,
        long profileVersion,
        String executionPlanDigest,
        String systemRecommendation,
        UUID candidateId,
        UUID datasetId,
        UUID revisionId,
        String releaseHash,
        String qaLeadVerdict,
        Instant decidedAt
    ) {
    }

    record ReleaseSource(
        UUID id,
        int ordinal,
        String sourceKey,
        String encryptedArtifactLocator,
        String contentSha256,
        String normalizedSha256,
        JsonNode sliceCodes
    ) {
    }

    record MaterializedSource(
        UUID id,
        int ordinal,
        String sourceKey,
        String contentSha256,
        String normalizedSha256,
        JsonNode sliceCodes,
        NormalizedContent content
    ) {
    }

    record MaterializeRelease(
        UUID candidateId,
        UUID datasetId,
        UUID revisionId,
        UUID eventId,
        UUID projectId,
        UUID programId,
        long expectedProgramRevision,
        int evaluatorCount,
        String actorId,
        UUID actorUserId,
        String idempotencyKeyHash,
        String requestFingerprint,
        UUID correlationId,
        Instant occurredAt,
        List<MaterializedSource> sources
    ) {
        public MaterializeRelease {
            sources = List.copyOf(sources);
            if (evaluatorCount < 1) {
                throw new IllegalArgumentException(
                    "evaluatorCount must be positive"
                );
            }
        }
    }

    record ReleaseCandidate(
        UUID candidateId,
        UUID programId,
        UUID projectId,
        UUID datasetId,
        UUID revisionId,
        String status,
        int itemCount,
        int evaluatorCount,
        String revisionContentHash,
        String releaseHash,
        long programRevision,
        Instant materializedAt,
        boolean idempotentReplay
    ) {
        public ReleaseCandidate replayed() {
            return new ReleaseCandidate(
                candidateId, programId, projectId, datasetId, revisionId,
                status, itemCount, evaluatorCount, revisionContentHash,
                releaseHash, programRevision, materializedAt, true
            );
        }
    }

    record DecideRelease(
        UUID decisionId,
        UUID contaminationEventId,
        UUID programEventId,
        UUID projectId,
        UUID programId,
        UUID candidateId,
        long expectedProgramRevision,
        String verdict,
        String rationale,
        String systemRecommendation,
        String releaseHash,
        String actorId,
        UUID actorUserId,
        String idempotencyKeyHash,
        String requestFingerprint,
        UUID correlationId,
        Instant occurredAt
    ) {
    }

    record ReleaseDecision(
        UUID decisionId,
        UUID candidateId,
        UUID programId,
        UUID projectId,
        UUID datasetId,
        UUID revisionId,
        String verdict,
        String systemRecommendation,
        String status,
        String releaseHash,
        long programRevision,
        Instant decidedAt,
        boolean idempotentReplay
    ) {
        public ReleaseDecision replayed() {
            return new ReleaseDecision(
                decisionId, candidateId, programId, projectId,
                datasetId, revisionId, verdict, systemRecommendation,
                status, releaseHash, programRevision, decidedAt, true
            );
        }
    }

    Mono<ReleaseContext> findContext(UUID projectId, UUID programId);

    Flux<ReleaseSource> listReleaseSources(UUID projectId, UUID programId);

    Mono<ReleaseCandidate> materialize(MaterializeRelease command);

    Mono<ReleaseDecision> decide(DecideRelease command);
}
