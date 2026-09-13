package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Blind annotation lifecycle for one independently owned evaluator dataset.
 * Every command carries the full dataset scope; no common Golden batch exists.
 */
public interface PushGoldenDatasetAnnotationPort {

    int TARGET_INCREMENT = 60;

    record RegressionItem(PushGoldenExecutionCandidatePort.AdjudicatedSource source,
        com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.PushInput input) { }

    record FinalizeRegression(UUID projectId, UUID goldenDatasetId, UUID waveId, long expectedWaveRevision,
        UUID datasetId, UUID revisionId, List<RegressionItem> items, String contentHash,
        String requestFingerprint, String idempotencyKeyHash, UUID actorUserId,
        Instant occurredAt, PushGoldenAiExecution aiExecution) {
        public FinalizeRegression { items = List.copyOf(items); }
    }

    record RegressionRevision(UUID waveId, UUID datasetId, UUID revisionId, String contentHash, boolean replay) { }

    Mono<RegressionRevision> findRegressionRevision(UUID projectId, UUID goldenDatasetId, UUID waveId);

    Mono<RegressionRevision> finalizeRegression(FinalizeRegression command);

    record DatasetContext(
        UUID id,
        UUID projectId,
        String evaluatorCode,
        String status,
        int requiredTarget,
        int maximumTarget,
        int labeledCount,
        int currentWaveNumber,
        long aggregateRevision
    ) {
    }

    record EligibleSource(
        UUID id,
        int importOrdinal,
        Instant sourceCreatedAt,
        String frozenInputHash,
        JsonNode sliceCodes,
        String artifactLocator
    ) {
    }

    record WaveUnit(
        UUID id,
        UUID sourceItemId,
        int ordinal,
        String frozenInputHash,
        JsonNode sliceCodes,
        UUID executionCandidateId
    ) {
        public WaveUnit {
            if ((sourceItemId == null) == (executionCandidateId == null)) {
                throw new IllegalArgumentException("Golden unit requires exactly one source identity");
            }
        }

        public WaveUnit(UUID id, UUID sourceItemId, int ordinal, String frozenInputHash, JsonNode sliceCodes) {
            this(id, sourceItemId, ordinal, frozenInputHash, sliceCodes, null);
        }
    }

    enum SourcePurpose { INDEPENDENT_SOURCE, EXECUTION_REGRESSION }

    record StartWave(
        UUID id,
        UUID eventId,
        UUID projectId,
        UUID goldenDatasetId,
        String evaluatorCode,
        int waveNumber,
        int targetSize,
        long expectedDatasetRevision,
        JsonNode selectionManifest,
        String selectionHash,
        List<WaveUnit> units,
        String requestFingerprint,
        String idempotencyKeyHash,
        String actorId,
        UUID actorUserId,
        UUID correlationId,
        Instant occurredAt,
        PushGoldenAiExecution aiExecution,
        SourcePurpose sourcePurpose
    ) {
        public StartWave {
            units = List.copyOf(units);
            java.util.Objects.requireNonNull(sourcePurpose);
            if (units.stream().anyMatch(unit ->
                (sourcePurpose == SourcePurpose.EXECUTION_REGRESSION) != (unit.executionCandidateId() != null))) {
                throw new IllegalArgumentException("Golden wave purpose must match every unit source");
            }
        }

        public StartWave(UUID id, UUID eventId, UUID projectId, UUID goldenDatasetId,
            String evaluatorCode, int waveNumber, int targetSize, long expectedDatasetRevision,
            JsonNode selectionManifest, String selectionHash, List<WaveUnit> units,
            String requestFingerprint, String idempotencyKeyHash, String actorId, UUID actorUserId,
            UUID correlationId, Instant occurredAt, PushGoldenAiExecution aiExecution) {
            this(id,eventId,projectId,goldenDatasetId,evaluatorCode,waveNumber,targetSize,expectedDatasetRevision,
                selectionManifest,selectionHash,units,requestFingerprint,idempotencyKeyHash,actorId,actorUserId,
                correlationId,occurredAt,aiExecution,SourcePurpose.INDEPENDENT_SOURCE);
        }

        public StartWave(
            UUID id,
            UUID eventId,
            UUID projectId,
            UUID goldenDatasetId,
            String evaluatorCode,
            int waveNumber,
            int targetSize,
            long expectedDatasetRevision,
            JsonNode selectionManifest,
            String selectionHash,
            List<WaveUnit> units,
            String requestFingerprint,
            String idempotencyKeyHash,
            String actorId,
            UUID actorUserId,
            UUID correlationId,
            Instant occurredAt
        ) {
            this(
                id, eventId, projectId, goldenDatasetId, evaluatorCode,
                waveNumber, targetSize, expectedDatasetRevision,
                selectionManifest, selectionHash, units,
                requestFingerprint, idempotencyKeyHash, actorId,
                actorUserId, correlationId, occurredAt, null
            );
        }
    }

    record Wave(
        UUID id,
        UUID goldenDatasetId,
        UUID projectId,
        String evaluatorCode,
        int waveNumber,
        String status,
        int targetSize,
        int selectedSize,
        int adjudicatedSize,
        String selectionHash,
        String requestFingerprint,
        long aggregateRevision,
        long datasetRevision,
        Instant createdAt,
        Instant updatedAt,
        boolean idempotentReplay,
        SourcePurpose sourcePurpose
    ) {
        public Wave(UUID id, UUID goldenDatasetId, UUID projectId, String evaluatorCode,
            int waveNumber, String status, int targetSize, int selectedSize, int adjudicatedSize,
            String selectionHash, String requestFingerprint, long aggregateRevision, long datasetRevision,
            Instant createdAt, Instant updatedAt, boolean idempotentReplay) {
            this(id, goldenDatasetId, projectId, evaluatorCode, waveNumber, status, targetSize,
                selectedSize, adjudicatedSize, selectionHash, requestFingerprint, aggregateRevision,
                datasetRevision, createdAt, updatedAt, idempotentReplay, SourcePurpose.INDEPENDENT_SOURCE);
        }

        public Wave replayed() {
            return new Wave(
                id, goldenDatasetId, projectId, evaluatorCode, waveNumber,
                status, targetSize, selectedSize, adjudicatedSize,
                selectionHash, requestFingerprint, aggregateRevision,
                datasetRevision,
                createdAt, updatedAt, true, sourcePurpose
            );
        }
    }

    record ClaimAssignment(
        UUID projectId,
        UUID goldenDatasetId,
        UUID actorUserId,
        boolean adjudicator,
        String leaseTokenHash,
        Duration leaseDuration,
        Instant now,
        UUID aiPrincipalGrantId
    ) {
        public ClaimAssignment(
            UUID projectId,
            UUID goldenDatasetId,
            UUID actorUserId,
            boolean adjudicator,
            String leaseTokenHash,
            Duration leaseDuration,
            Instant now
        ) {
            this(
                projectId, goldenDatasetId, actorUserId, adjudicator,
                leaseTokenHash, leaseDuration, now, null
            );
        }
    }

    /** Internal source identity only; never serialize this into the blind assignment DTO. */
    record ExecutionSource(UUID candidateId, String artifactHash, Instant expiresAt) {
        public ExecutionSource {
            java.util.Objects.requireNonNull(candidateId);
            java.util.Objects.requireNonNull(expiresAt);
            if (artifactHash == null || !artifactHash.matches("[a-f0-9]{64}")) {
                throw new IllegalArgumentException("Invalid execution source digest");
            }
        }
    }

    record Assignment(
        UUID id,
        UUID unitId,
        UUID waveId,
        UUID goldenDatasetId,
        UUID projectId,
        String evaluatorCode,
        String role,
        long aggregateRevision,
        UUID actorUserId,
        UUID sourceItemId,
        int ordinal,
        String artifactLocator,
        Instant leaseExpiresAt,
        int completedByActor,
        int totalInDataset,
        ExecutionSource executionSource
    ) {
        public Assignment {
            if ((sourceItemId == null) == (executionSource == null)) {
                throw new IllegalArgumentException("Assignment requires exactly one source kind");
            }
        }
        public Assignment(UUID id, UUID unitId, UUID waveId, UUID goldenDatasetId,
            UUID projectId, String evaluatorCode, String role, long aggregateRevision,
            UUID actorUserId, UUID sourceItemId, int ordinal, String artifactLocator,
            Instant leaseExpiresAt, int completedByActor, int totalInDataset) {
            this(id, unitId, waveId, goldenDatasetId, projectId, evaluatorCode, role,
                aggregateRevision, actorUserId, sourceItemId, ordinal, artifactLocator,
                leaseExpiresAt, completedByActor, totalInDataset, null);
        }
    }

    record PrimaryVote(
        String role,
        String label,
        String rationale,
        Instant submittedAt
    ) {
    }

    record SubmitVote(
        UUID voteId,
        UUID projectId,
        UUID goldenDatasetId,
        UUID unitId,
        UUID actorUserId,
        boolean adjudication,
        long expectedAssignmentRevision,
        String leaseTokenHash,
        String label,
        String rationale,
        String requestFingerprint,
        String idempotencyKeyHash,
        UUID correlationId,
        Instant submittedAt,
        PushGoldenAiExecution aiExecution
    ) {
        public SubmitVote(
            UUID voteId,
            UUID projectId,
            UUID goldenDatasetId,
            UUID unitId,
            UUID actorUserId,
            boolean adjudication,
            long expectedAssignmentRevision,
            String leaseTokenHash,
            String label,
            String rationale,
            String requestFingerprint,
            String idempotencyKeyHash,
            UUID correlationId,
            Instant submittedAt
        ) {
            this(
                voteId, projectId, goldenDatasetId, unitId, actorUserId,
                adjudication, expectedAssignmentRevision, leaseTokenHash,
                label, rationale, requestFingerprint, idempotencyKeyHash,
                correlationId, submittedAt, null
            );
        }
    }

    record VoteResult(
        UUID voteId,
        UUID unitId,
        UUID waveId,
        UUID goldenDatasetId,
        String evaluatorCode,
        String role,
        String label,
        String unitState,
        String waveStatus,
        long waveRevision,
        Instant submittedAt,
        boolean idempotentReplay
    ) {
        public VoteResult replayed() {
            return new VoteResult(
                voteId, unitId, waveId, goldenDatasetId, evaluatorCode,
                role, label, unitState, waveStatus, waveRevision,
                submittedAt, true
            );
        }
    }

    record Observation(
        UUID unitId,
        UUID waveId,
        int ordinal,
        JsonNode sliceCodes,
        String assignmentState,
        String reviewerALabel,
        String reviewerBLabel,
        String finalLabel
    ) {
    }

    record AssessReadiness(
        UUID id,
        UUID eventId,
        UUID projectId,
        UUID goldenDatasetId,
        String evaluatorCode,
        UUID waveId,
        long expectedDatasetRevision,
        long expectedWaveRevision,
        String status,
        int requiredTarget,
        int labeledCount,
        int oraclePositiveCount,
        int oracleNegativeCount,
        int minimumSliceCount,
        Double agreementAlpha,
        Double agreementAlphaLower,
        Double agreementCiHalfWidth,
        JsonNode reasonCodes,
        JsonNode assessmentSnapshot,
        String assessmentHash,
        String requestFingerprint,
        String idempotencyKeyHash,
        String actorId,
        UUID actorUserId,
        UUID correlationId,
        Instant assessedAt,
        PushGoldenAiExecution aiExecution
    ) {
        public AssessReadiness(
            UUID id,
            UUID eventId,
            UUID projectId,
            UUID goldenDatasetId,
            String evaluatorCode,
            UUID waveId,
            long expectedDatasetRevision,
            long expectedWaveRevision,
            String status,
            int requiredTarget,
            int labeledCount,
            int oraclePositiveCount,
            int oracleNegativeCount,
            int minimumSliceCount,
            Double agreementAlpha,
            Double agreementAlphaLower,
            Double agreementCiHalfWidth,
            JsonNode reasonCodes,
            JsonNode assessmentSnapshot,
            String assessmentHash,
            String requestFingerprint,
            String idempotencyKeyHash,
            String actorId,
            UUID actorUserId,
            UUID correlationId,
            Instant assessedAt
        ) {
            this(
                id, eventId, projectId, goldenDatasetId, evaluatorCode,
                waveId, expectedDatasetRevision, expectedWaveRevision,
                status, requiredTarget, labeledCount, oraclePositiveCount,
                oracleNegativeCount, minimumSliceCount, agreementAlpha,
                agreementAlphaLower, agreementCiHalfWidth, reasonCodes,
                assessmentSnapshot, assessmentHash, requestFingerprint,
                idempotencyKeyHash, actorId, actorUserId, correlationId,
                assessedAt, null
            );
        }
    }

    record ReadinessResult(
        UUID id,
        UUID goldenDatasetId,
        UUID waveId,
        String evaluatorCode,
        int assessmentSequence,
        String status,
        int labeledCount,
        int oraclePositiveCount,
        int oracleNegativeCount,
        int minimumSliceCount,
        Double agreementAlpha,
        Double agreementAlphaLower,
        Double agreementCiHalfWidth,
        List<String> reasonCodes,
        String readinessHash,
        String datasetStatus,
        long datasetRevision,
        long waveRevision,
        Instant assessedAt,
        boolean idempotentReplay
    ) {
        public ReadinessResult {
            reasonCodes = List.copyOf(reasonCodes);
        }

        public ReadinessResult replayed() {
            return new ReadinessResult(
                id, goldenDatasetId, waveId, evaluatorCode,
                assessmentSequence, status, labeledCount,
                oraclePositiveCount, oracleNegativeCount, minimumSliceCount,
                agreementAlpha, agreementAlphaLower, agreementCiHalfWidth,
                reasonCodes, readinessHash, datasetStatus, datasetRevision,
                waveRevision, assessedAt, true
            );
        }
    }

    Mono<DatasetContext> findContext(UUID projectId, UUID goldenDatasetId);

    Mono<Integer> nextRegressionWaveNumber(UUID projectId, UUID goldenDatasetId);

    Flux<EligibleSource> listEligibleSources(
        UUID projectId,
        UUID goldenDatasetId
    );

    Mono<Wave> findWave(
        UUID projectId,
        UUID goldenDatasetId,
        UUID waveId
    );

    Mono<Wave> findCurrentWave(
        UUID projectId,
        UUID goldenDatasetId
    );

    Mono<Wave> startWave(StartWave command);

    Mono<Assignment> claim(ClaimAssignment command);

    /** Platform worker: atomically claim the exact persisted packet, never the next unrelated unit. */
    Mono<List<Assignment>> claimExactPacket(
        PushGoldenInferencePort.Lease lease, ClaimAssignment command, List<UUID> assignmentIds
    );

    Flux<PrimaryVote> primaryVotesForAdjudication(
        UUID projectId,
        UUID goldenDatasetId,
        UUID unitId,
        UUID assignmentId,
        UUID actorUserId,
        Instant now
    );

    Mono<VoteResult> submit(SubmitVote command);

    Flux<Observation> listObservations(
        UUID projectId,
        UUID goldenDatasetId
    );

    Mono<ReadinessResult> assessReadiness(AssessReadiness command);
}
