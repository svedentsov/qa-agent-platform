package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.databind.JsonNode;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/** Durable ownership and payload-free evidence for successor independent control. */
public interface PushGoldenWorkingSuccessorControlPort {
    record Claimed(
        UUID successorId,
        UUID projectId,
        UUID programId,
        UUID goldenDatasetId,
        UUID candidateRevisionId,
        String candidateContentSha256,
        String candidateHash,
        String evaluatorCode,
        UUID evaluatorVersionId,
        UUID profilePublicationId,
        UUID actorId,
        JsonNode profileBinding,
        UUID controlDatasetId,
        UUID controlRevisionId,
        String controlContentSha256,
        int controlItemCount,
        UUID controlRunId,
        String isolationEvidenceHash,
        String state,
        long fenceGeneration
    ) { }

    record IsolationReceipt(
        UUID id,
        String bindingCanonicalJson,
        String bindingHash,
        String evidenceCanonicalJson,
        String evidenceHash,
        String referenceScopeHash,
        String requestHash,
        Instant auditedAt
    ) { }

    record ReleaseReceipt(
        UUID id,
        String releaseCanonicalJson,
        String releaseHash,
        Instant releasedAt
    ) { }

    Mono<Claimed> claimNext(String ownerId, Duration leaseDuration);

    Mono<Void> sealIsolation(Claimed claimed, String ownerId, IsolationReceipt receipt);

    Mono<Void> attachRun(Claimed claimed, String ownerId, UUID controlRunId, Instant now);

    Mono<Void> finish(
        Claimed claimed,
        String ownerId,
        boolean passed,
        String failureCode,
        Instant completedAt
    );

    Mono<Void> release(Claimed claimed, String ownerId, ReleaseReceipt receipt);
}
