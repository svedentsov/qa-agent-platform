package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import java.time.Instant;
import java.util.UUID;

/** Internal database projections. No oracle, generated intent, or previous packet decisions are selected. */
public interface PushGoldenReviewPlanningPort {
    record Context(UUID projectId, UUID programId, UUID goldenDatasetId, UUID waveId, UUID evaluatorVersionId,
                   String evaluatorCode, String role, UUID principalGrantId, String provider, String model,
                   String authorityHash, String instructionHash, JsonNode definition, JsonNode policy,
                   JsonNode profileBinding) { }
    record Source(UUID assignmentId, UUID unitId, int ordinal, String inputHash, UUID sourceItemId,
                  UUID executionCandidateId, String artifactLocator, String executionArtifactHash, Instant expiresAt,
                  String executionStatus) { }
    record PrimaryReview(String role, String label, String rationale) { }

    Mono<Context> context(PushGoldenInferencePort.Lease lease, UUID datasetId, UUID waveId, String role, UUID initiatedBy);
    Flux<Source> pending(Context context, int limit);
    Flux<PrimaryReview> primaryReviews(Context context, UUID unitId);
}
