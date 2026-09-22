package com.svedentsov.qa.pushquality.evaluatorquality.application;

import reactor.core.publisher.Mono;

import java.util.UUID;

import static com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferencePort.Lease;

/**
 * Content-free read model used to reconcile durable native stage attempts with
 * the canonical wave, control and release journals. It never exposes an input,
 * oracle, request, response, or model output.
 */
public interface PushGoldenPipelineStageEvidencePort {

    record DatasetProgress(
        String pipelineStatus,
        String pipelineFailureCode,
        String exhaustionFailureCode,
        String datasetStatus,
        String readinessHash,
        UUID waveId,
        String waveStatus,
        String waveSelectionHash,
        int selectedSize,
        int adjudicatedSize
    ) {
    }

    record ControlProgress(
        UUID controlId,
        String controlState,
        String controlFailureCode,
        UUID nativeControlRunId,
        String nativeControlRunStatus,
        UUID successorId,
        String successorState,
        String successorDecision,
        String successorFailureCode,
        String successorReleaseHash
    ) {
    }

    /** Reads the current native target only while the supplied parent fence is live. */
    Mono<DatasetProgress> dataset(Lease lease, UUID goldenDatasetId);

    /** Empty means that materialization has not yet initialized native control. */
    Mono<ControlProgress> control(Lease lease, UUID goldenDatasetId);
}
