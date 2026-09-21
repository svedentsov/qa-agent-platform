package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferencePort.Lease;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * PostgreSQL boundary for oracle-free source candidates.  A candidate is
 * metadata only: its immutable payload is already addressed by the
 * PostgreSQL dataset-artifact store and is never read from a filesystem.
 */
public interface PushGoldenNativeSourceCandidatePort {

    Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");

    record StageCandidate(
        UUID id,
        UUID goldenDatasetId,
        UUID projectId,
        String evaluatorCode,
        UUID importId,
        int ordinal,
        String sourceKey,
        Instant sourceCreatedAt,
        String artifactLocator,
        long artifactSizeBytes,
        String artifactSha256,
        String contentSha256,
        String normalizedSha256,
        String semanticFingerprint,
        String templateFamilyFingerprint,
        String sliceCodesJson,
        String sourceIntentHash,
        String lineageHash,
        String candidateHash,
        String createdBy,
        Instant createdAt
    ) {
        public StageCandidate {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(goldenDatasetId, "goldenDatasetId");
            Objects.requireNonNull(projectId, "projectId");
            requireText(evaluatorCode, "evaluatorCode");
            Objects.requireNonNull(importId, "importId");
            if (ordinal < 1) {
                throw new IllegalArgumentException("ordinal must be positive");
            }
            requireText(sourceKey, "sourceKey");
            Objects.requireNonNull(sourceCreatedAt, "sourceCreatedAt");
            if (!canonicalSourceLocator(projectId, goldenDatasetId, id)
                .equals(artifactLocator)) {
                throw new IllegalArgumentException(
                    "artifactLocator must address the candidate source"
                );
            }
            if (artifactSizeBytes < 1) {
                throw new IllegalArgumentException("artifactSizeBytes must be positive");
            }
            requireSha256(artifactSha256, "artifactSha256");
            requireSha256(contentSha256, "contentSha256");
            requireSha256(normalizedSha256, "normalizedSha256");
            requireSha256(semanticFingerprint, "semanticFingerprint");
            requireSha256(templateFamilyFingerprint, "templateFamilyFingerprint");
            requireSha256(sourceIntentHash, "sourceIntentHash");
            requireSha256(lineageHash, "lineageHash");
            requireSha256(candidateHash, "candidateHash");
            requireText(sliceCodesJson, "sliceCodesJson");
            requireText(createdBy, "createdBy");
            Objects.requireNonNull(createdAt, "createdAt");
        }

        public static String canonicalSourceLocator(
            UUID projectId,
            UUID goldenDatasetId,
            UUID sourceItemId
        ) {
            return "pushquality://projects/" + projectId
                + "/golden-datasets/" + goldenDatasetId
                + "/source/" + sourceItemId;
        }

        private static void requireText(String value, String field) {
            if (value == null || value.isBlank()) {
                throw new IllegalArgumentException(field + " is required");
            }
        }

        private static void requireSha256(String value, String field) {
            if (value == null || !SHA256.matcher(value).matches()) {
                throw new IllegalArgumentException(
                    field + " must be lowercase SHA-256"
                );
            }
        }
    }

    record PreparationResult(
        int requested,
        int inspected,
        int promoted,
        int rejected,
        List<UUID> promotedCandidateIds,
        List<String> rejectionCodes
    ) {
        public PreparationResult {
            if (requested < 1 || inspected < 0 || promoted < 0 || rejected < 0
                || promoted > requested || promoted + rejected > inspected) {
                throw new IllegalArgumentException("Invalid source preparation result");
            }
            promotedCandidateIds = List.copyOf(
                Objects.requireNonNull(promotedCandidateIds, "promotedCandidateIds")
            );
            rejectionCodes = List.copyOf(
                Objects.requireNonNull(rejectionCodes, "rejectionCodes")
            );
            if (promotedCandidateIds.size() != promoted
                || rejectionCodes.size() != rejected) {
                throw new IllegalArgumentException("Source preparation evidence count mismatch");
            }
        }
    }

    /** Idempotent metadata insertion; no payload is accepted by this port. */
    Mono<Void> stage(StageCandidate candidate);

    /**
     * Promotes at most the requested number of currently unused candidates in
     * the caller's worker transaction and records every rejected gate result.
     */
    Mono<PreparationResult> prepare(
        Lease lease,
        UUID goldenDatasetId,
        UUID intendedWaveId,
        int requested,
        UUID actorUserId
    );
}
