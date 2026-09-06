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
 * Oracle-free read model for independently owned per-evaluator Golden data.
 */
public interface PushGoldenDatasetPort {

    record DatasetSummary(
        UUID id,
        UUID programId,
        UUID evaluatorPlanId,
        UUID projectId,
        String evaluatorCode,
        UUID anchorEvaluatorVersionId,
        int anchorEvaluatorVersionNumber,
        String oracleContractHash,
        String compatibilityPolicyHash,
        String authorityModel,
        String authorityManifestHash,
        String status,
        Instant sourceCutoffAt,
        int participantCount,
        int sourceItemCount,
        int currentWaveNumber,
        int requiredTarget,
        int maximumTarget,
        int labeledCount,
        String overlapStatus,
        int pendingOverlapCount,
        String readinessHash,
        String contaminationStatus,
        UUID materializedDatasetId,
        UUID materializedRevisionId,
        UUID publishedDatasetId,
        UUID publishedRevisionId,
        String publishedReleaseHash,
        long aggregateRevision,
        Instant updatedAt
    ) {

    }

    record Progress(
        UUID projectId,
        UUID programId,
        int published,
        int ready,
        int blocked,
        int inProgress,
        int total,
        boolean allPublished,
        String stage,
        String runStatus,
        int stageCompleted,
        int stageRequired,
        int sourceItemCount,
        int requiredSourceItemCount,
        int annotationUnitCount,
        int reviewVoteCount,
        int oracleCount,
        int readinessDatasetCount,
        int releaseCandidateCount,
        int completedControlCount,
        int failedControlCount,
        int publishedRevisionCount,
        String currentEvaluatorCode,
        Instant startedAt,
        Instant updatedAt,
        boolean activityFresh,
        int staleAfterSeconds,
        String failureCode
    ) {
    }

    record ParticipantAssignment(
        UUID id,
        UUID membershipId,
        UUID userId,
        String role,
        String assignmentReason,
        String principalType,
        UUID aiPrincipalGrantId
    ) {
    }

    record FreezeRegistry(
        UUID eventId,
        UUID projectId,
        UUID goldenDatasetId,
        long expectedRevision,
        List<ParticipantAssignment> participants,
        JsonNode registrySnapshot,
        String requestFingerprint,
        String idempotencyKeyHash,
        String actorId,
        UUID actorUserId,
        UUID correlationId,
        Instant occurredAt,
        PushGoldenAiExecution aiExecution
    ) {
        public FreezeRegistry {
            participants = List.copyOf(participants);
        }

    }

    record FrozenRegistry(
        UUID goldenDatasetId,
        UUID projectId,
        String evaluatorCode,
        String status,
        int participantCount,
        String registryHash,
        String authorityModel,
        String authorityManifestHash,
        Instant sourceCutoffAt,
        long aggregateRevision,
        Instant updatedAt,
        boolean idempotentReplay
    ) {

        public FrozenRegistry replayed() {
            return new FrozenRegistry(
                goldenDatasetId, projectId, evaluatorCode, status,
                participantCount, registryHash, authorityModel,
                authorityManifestHash, sourceCutoffAt,
                aggregateRevision, updatedAt, true
            );
        }
    }

    record ImportDataset(
        UUID id,
        UUID projectId,
        String evaluatorCode,
        String status,
        Instant sourceCutoffAt,
        String sourceManifestHash,
        int sourceItemCount,
        int requiredTarget,
        int maximumTarget,
        String overlapStatus,
        int pendingOverlapCount,
        String contaminationStatus,
        UUID latestAttestationId,
        long aggregateRevision
    ) {
    }

    record IsolationReference(
        String storageKind,
        String candidateScope,
        String candidateKey,
        String contentSha256,
        String normalizedSha256,
        String semanticFingerprint,
        String templateFamilyFingerprint,
        UUID ownerId,
        UUID sourceItemId,
        String artifactLocator,
        NormalizedContent inlineContent
    ) {
    }

    record ImportSourceItem(
        UUID id,
        int ordinal,
        String sourceKey,
        Instant sourceCreatedAt,
        String artifactLocator,
        String contentSha256,
        String normalizedSha256,
        String semanticFingerprint,
        String templateFamilyFingerprint,
        JsonNode sliceCodes,
        boolean nearReviewRequired
    ) {
    }

    /**
     * Read-only source value metadata. The private artifact locator never
     * crosses the API boundary; the application service resolves it to the
     * actual input only after project and permission checks.
     */
    record SourceValueReference(
        UUID id,
        UUID goldenDatasetId,
        UUID projectId,
        String evaluatorCode,
        int ordinal,
        String sourceKey,
        Instant sourceCreatedAt,
        String artifactLocator,
        JsonNode sliceCodes,
        String eligibilityStatus,
        String exclusionReason,
        long aggregateRevision,
        Instant updatedAt
    ) {
    }

    record OverlapCandidate(
        UUID id,
        UUID sourceItemId,
        String matchKind,
        String candidateScope,
        String candidateKey,
        String candidateHash,
        double similarity
    ) {
    }

    record ImportCorpus(
        UUID id,
        UUID eventId,
        UUID goldenDatasetId,
        UUID projectId,
        String evaluatorCode,
        long expectedRevision,
        String artifactName,
        String artifactSha256,
        long artifactSizeBytes,
        String artifactLocator,
        Instant sourceCreatedAt,
        JsonNode importManifest,
        String requestFingerprint,
        String idempotencyKeyHash,
        String actorId,
        UUID actorUserId,
        UUID correlationId,
        Instant importedAt,
        List<ImportSourceItem> items,
        List<OverlapCandidate> nearMatches,
        PushGoldenAiExecution aiExecution
    ) {
        public ImportCorpus {
            items = List.copyOf(items);
            nearMatches = List.copyOf(nearMatches);
        }

        public ImportCorpus(
            UUID id,
            UUID eventId,
            UUID goldenDatasetId,
            UUID projectId,
            String evaluatorCode,
            long expectedRevision,
            String artifactName,
            String artifactSha256,
            long artifactSizeBytes,
            String artifactLocator,
            Instant sourceCreatedAt,
            JsonNode importManifest,
            String requestFingerprint,
            String idempotencyKeyHash,
            String actorId,
            UUID actorUserId,
            UUID correlationId,
            Instant importedAt,
            List<ImportSourceItem> items,
            List<OverlapCandidate> nearMatches
        ) {
            this(
                id, eventId, goldenDatasetId, projectId, evaluatorCode,
                expectedRevision, artifactName, artifactSha256,
                artifactSizeBytes, artifactLocator,
                sourceCreatedAt, importManifest, requestFingerprint,
                idempotencyKeyHash, actorId, actorUserId, correlationId,
                importedAt, items, nearMatches, null
            );
        }
    }

    record CorpusImportReceipt(
        UUID id,
        UUID goldenDatasetId,
        UUID projectId,
        String evaluatorCode,
        String status,
        String artifactSha256,
        int rowCount,
        int eligibleCount,
        int pendingNearSourceCount,
        int nearCandidateCount,
        String importManifestHash,
        long aggregateRevision,
        Instant importedAt,
        boolean idempotentReplay
    ) {
        public CorpusImportReceipt replayed() {
            return new CorpusImportReceipt(
                id, goldenDatasetId, projectId, evaluatorCode, status,
                artifactSha256, rowCount, eligibleCount,
                pendingNearSourceCount, nearCandidateCount,
                importManifestHash, aggregateRevision, importedAt, true
            );
        }
    }

    /** Immutable command evidence, used before re-reading an import's own history. */
    record StoredCorpusImport(
        UUID id,
        JsonNode importManifest,
        String requestFingerprint,
        String artifactLocator,
        String importedBy,
        UUID importedByUserId,
        UUID initiatedByUserId,
        PushGoldenAiExecution aiExecution
    ) {
    }

    record DatasetOverlapCandidate(
        UUID id,
        UUID goldenDatasetId,
        UUID projectId,
        String evaluatorCode,
        UUID sourceItemId,
        int sourceOrdinal,
        String sourceKey,
        String matchKind,
        String candidateScope,
        String candidateKey,
        String candidateHash,
        double similarity,
        String status,
        long aggregateRevision,
        Instant createdAt
    ) {
    }

    record ReviewOverlap(
        UUID reviewId,
        UUID eventId,
        UUID projectId,
        UUID goldenDatasetId,
        UUID candidateId,
        long expectedCandidateRevision,
        String decision,
        String rationale,
        JsonNode reviewSnapshot,
        String requestFingerprint,
        String idempotencyKeyHash,
        String actorId,
        UUID actorUserId,
        UUID correlationId,
        Instant reviewedAt,
        PushGoldenAiExecution aiExecution
    ) {
        public ReviewOverlap(
            UUID reviewId,
            UUID eventId,
            UUID projectId,
            UUID goldenDatasetId,
            UUID candidateId,
            long expectedCandidateRevision,
            String decision,
            String rationale,
            JsonNode reviewSnapshot,
            String requestFingerprint,
            String idempotencyKeyHash,
            String actorId,
            UUID actorUserId,
            UUID correlationId,
            Instant reviewedAt
        ) {
            this(
                reviewId, eventId, projectId, goldenDatasetId, candidateId,
                expectedCandidateRevision, decision, rationale,
                reviewSnapshot, requestFingerprint, idempotencyKeyHash,
                actorId, actorUserId, correlationId, reviewedAt, null
            );
        }
    }

    record DatasetOverlapDecision(
        UUID candidateId,
        UUID goldenDatasetId,
        UUID sourceItemId,
        String evaluatorCode,
        String decision,
        String sourceEligibilityStatus,
        int remainingCandidatesForSource,
        int remainingCandidatesForDataset,
        long candidateRevision,
        long datasetRevision,
        Instant reviewedAt,
        boolean idempotentReplay
    ) {
        public DatasetOverlapDecision replayed() {
            return new DatasetOverlapDecision(
                candidateId, goldenDatasetId, sourceItemId, evaluatorCode,
                decision, sourceEligibilityStatus,
                remainingCandidatesForSource,
                remainingCandidatesForDataset, candidateRevision,
                datasetRevision, reviewedAt, true
            );
        }
    }

    record AttestCorpus(
        UUID id,
        UUID eventId,
        UUID projectId,
        UUID goldenDatasetId,
        long expectedRevision,
        String targetStatus,
        String reasonCode,
        String rationale,
        JsonNode evidence,
        String requestFingerprint,
        String idempotencyKeyHash,
        String actorId,
        UUID actorUserId,
        UUID correlationId,
        Instant occurredAt,
        PushGoldenAiExecution aiExecution
    ) {
        public AttestCorpus(
            UUID id,
            UUID eventId,
            UUID projectId,
            UUID goldenDatasetId,
            long expectedRevision,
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
            this(
                id, eventId, projectId, goldenDatasetId, expectedRevision,
                targetStatus, reasonCode, rationale, evidence,
                requestFingerprint, idempotencyKeyHash, actorId,
                actorUserId, correlationId, occurredAt, null
            );
        }
    }

    record DatasetCorpusAttestation(
        UUID id,
        UUID goldenDatasetId,
        UUID projectId,
        String evaluatorCode,
        int eventSequence,
        String targetStatus,
        String reasonCode,
        String evidenceHash,
        long aggregateRevision,
        Instant occurredAt,
        boolean idempotentReplay
    ) {
        public DatasetCorpusAttestation replayed() {
            return new DatasetCorpusAttestation(
                id, goldenDatasetId, projectId, evaluatorCode,
                eventSequence, targetStatus, reasonCode, evidenceHash,
                aggregateRevision, occurredAt, true
            );
        }
    }

    record FreezeCorpus(
        UUID eventId,
        UUID projectId,
        UUID goldenDatasetId,
        long expectedRevision,
        String requestFingerprint,
        String idempotencyKeyHash,
        String actorId,
        UUID actorUserId,
        UUID correlationId,
        Instant occurredAt,
        PushGoldenAiExecution aiExecution
    ) {
        public FreezeCorpus(
            UUID eventId,
            UUID projectId,
            UUID goldenDatasetId,
            long expectedRevision,
            String requestFingerprint,
            String idempotencyKeyHash,
            String actorId,
            UUID actorUserId,
            UUID correlationId,
            Instant occurredAt
        ) {
            this(
                eventId, projectId, goldenDatasetId, expectedRevision,
                requestFingerprint, idempotencyKeyHash, actorId,
                actorUserId, correlationId, occurredAt, null
            );
        }
    }

    record FrozenCorpus(
        UUID goldenDatasetId,
        UUID projectId,
        String evaluatorCode,
        String status,
        String sourceManifestHash,
        int sourceItemCount,
        String contaminationStatus,
        UUID contaminationAttestationId,
        long aggregateRevision,
        Instant frozenAt,
        boolean idempotentReplay
    ) {
        public FrozenCorpus replayed() {
            return new FrozenCorpus(
                goldenDatasetId, projectId, evaluatorCode, status,
                sourceManifestHash, sourceItemCount, contaminationStatus,
                contaminationAttestationId, aggregateRevision, frozenAt, true
            );
        }
    }

    Flux<DatasetSummary> list(UUID projectId, UUID programId);

    /**
     * Returns every Golden aggregate, materialized and published dataset id
     * owned by the project, including historical programs. These ids are
     * implementation identities and are used only to suppress physical rows
     * from the canonical catalog union.
     */
    Flux<UUID> listBackingDatasetIds(UUID projectId);

    /**
     * Resolves the newest project program that actually owns per-evaluator
     * Golden datasets. This keeps the unified dataset catalog independent from
     * profile-selection UI while preserving the exact program boundary.
     */
    Mono<UUID> findLatestProgramId(UUID projectId);

    Flux<DatasetSummary> listForEvaluator(UUID projectId, String evaluatorCode, UUID afterId, int limit);

    Mono<DatasetSummary> find(
        UUID projectId,
        UUID goldenDatasetId
    );

    Flux<SourceValueReference> listSourceValues(
        UUID projectId,
        UUID goldenDatasetId,
        int offset,
        int limit
    );

    Mono<Long> countSourceValues(
        UUID projectId,
        UUID goldenDatasetId
    );

    Mono<Progress> progress(UUID projectId, UUID programId);

    Mono<FrozenRegistry> freezeRegistry(FreezeRegistry command);

    Mono<ImportDataset> findImportDataset(
        UUID projectId,
        UUID goldenDatasetId
    );

    /** Exact immutable evaluator-plan binding used to select consumed inputs. */
    Mono<JsonNode> findFrozenInputBinding(
        UUID projectId,
        UUID goldenDatasetId
    );

    Flux<IsolationReference> listIsolationReferences(
        UUID projectId,
        UUID goldenDatasetId,
        Instant sourceCutoffAt
    );

    Flux<IsolationReference> listControlIsolationReferences(
        UUID projectId,
        UUID goldenDatasetId,
        UUID excludeDatasetId,
        UUID excludeRevisionId,
        Instant controlCutoffAt
    );

    /** Project-wide source census for a standalone HELD_OUT revision. */
    Flux<IsolationReference> listStandaloneControlIsolationReferences(
        UUID projectId,
        UUID excludeDatasetId,
        UUID excludeRevisionId,
        Instant sourceCutoffAt
    );

    Mono<CorpusImportReceipt> importCorpus(ImportCorpus command);

    Mono<StoredCorpusImport> findStoredCorpusImport(
        UUID projectId,
        UUID goldenDatasetId,
        String idempotencyKeyHash
    );

    Flux<DatasetOverlapCandidate> listOverlapCandidates(
        UUID projectId,
        UUID goldenDatasetId,
        boolean pendingOnly
    );

    Mono<DatasetOverlapCandidate> findOverlapCandidate(
        UUID projectId,
        UUID goldenDatasetId,
        UUID candidateId
    );

    Mono<DatasetOverlapDecision> reviewOverlap(ReviewOverlap command);

    Mono<DatasetCorpusAttestation> attestCorpus(AttestCorpus command);

    Mono<FrozenCorpus> freezeCorpus(FreezeCorpus command);
}
