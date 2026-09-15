package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts
    .NormalizedContent;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Persistence boundary for one-evaluator Golden releases. Every command is
 * scoped by the independent Golden dataset id; the program is only an index.
 */
public interface PushGoldenDatasetReleasePort {

    record ReleaseContext(
        UUID goldenDatasetId,
        UUID programId,
        UUID projectId,
        String evaluatorCode,
        UUID anchorEvaluatorVersionId,
        int anchorEvaluatorVersionNumber,
        String status,
        long aggregateRevision,
        int itemCount,
        String registryHash,
        String sourceManifestHash,
        String readinessHash,
        String contaminationStatus,
        UUID attestationId,
        String attestationHash,
        String oracleContractHash,
        String compatibilityPolicyHash,
        UUID candidateId,
        UUID datasetId,
        UUID revisionId,
        String revisionContentHash,
        String oracleManifestHash,
        String releaseHash,
        Instant publishedAt,
        String authorityModel,
        String authorityManifestHash,
        String assuranceModel,
        UUID releaseExecutionReceiptId
    ) {
    }

    record ReleaseSource(
        UUID id,
        int ordinal,
        String sourceKey,
        String artifactLocator,
        String contentSha256,
        String normalizedSha256,
        JsonNode sliceCodes,
        JsonNode oracleSnapshot,
        String oracleHash,
        String finalLabel
    ) {
    }

    record MaterializedSource(
        UUID id,
        int ordinal,
        String sourceKey,
        String contentSha256,
        String normalizedSha256,
        JsonNode sliceCodes,
        JsonNode oracleSnapshot,
        String oracleHash,
        String finalLabel,
        NormalizedContent content
    ) {
    }

    record MaterializeRelease(
        UUID candidateId,
        UUID datasetId,
        UUID revisionId,
        UUID contaminationEventId,
        UUID eventId,
        UUID projectId,
        UUID goldenDatasetId,
        long expectedDatasetRevision,
        String actorId,
        UUID actorUserId,
        String idempotencyKeyHash,
        String requestFingerprint,
        UUID correlationId,
        Instant occurredAt,
        List<MaterializedSource> sources,
        String authorityModel,
        String authorityManifestHash,
        String assuranceModel,
        UUID releaseExecutionReceiptId,
        PushGoldenAiExecution aiExecution,
        String evaluatorCode
    ) {
        public MaterializeRelease {
            sources = List.copyOf(sources);
        }

    }

    record ReleaseCandidate(
        UUID candidateId,
        UUID goldenDatasetId,
        UUID projectId,
        String evaluatorCode,
        UUID anchorEvaluatorVersionId,
        UUID datasetId,
        UUID revisionId,
        String status,
        int itemCount,
        String revisionContentHash,
        String oracleManifestHash,
        String releaseHash,
        long datasetRevision,
        Instant materializedAt,
        boolean idempotentReplay,
        String authorityModel,
        String authorityManifestHash,
        String assuranceModel,
        UUID releaseExecutionReceiptId
    ) {

        public ReleaseCandidate replayed() {
            return new ReleaseCandidate(
                candidateId, goldenDatasetId, projectId, evaluatorCode,
                anchorEvaluatorVersionId, datasetId, revisionId, status,
                itemCount, revisionContentHash, oracleManifestHash,
                releaseHash, datasetRevision, materializedAt, true,
                authorityModel, authorityManifestHash, assuranceModel,
                releaseExecutionReceiptId
            );
        }
    }

    /**
     * Authoritative, oracle-free snapshot of a completed exact-evaluator
     * quality comparison. The GOLDEN side must be this release candidate's
     * materialized HELD_OUT revision; the other side must be an independently
     * published PRODUCTION revision.
     */
    Mono<ReleaseContext> findContext(
        UUID projectId,
        UUID goldenDatasetId
    );

    Flux<ReleaseSource> listReleaseSources(
        UUID projectId,
        UUID goldenDatasetId
    );

    Mono<ReleaseCandidate> materialize(MaterializeRelease command);
}
