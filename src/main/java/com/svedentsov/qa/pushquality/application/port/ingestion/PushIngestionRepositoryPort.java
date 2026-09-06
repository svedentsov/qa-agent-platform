package com.svedentsov.qa.pushquality.application.port.ingestion;

import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.IngestionArtifactBatch;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.IngestedRow;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.IngestionContext;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenIsolationEvidence;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Owns normalized-row ingestion persistence and checkpoint verification.
 */
public interface PushIngestionRepositoryPort {

    Mono<IngestionContext> loadContext(UUID projectId, UUID runId);

    /** Capture is opt-in through an existing project Golden program, not global retention. */
    Mono<Boolean> requiresIsolationEvidence(UUID projectId);

    Mono<Boolean> verifyPersistedCorrection(
        IngestionContext context
    );

    Mono<Void> persistRows(
        ClaimedJob job,
        IngestionContext context,
        List<IngestedRow> rows,
        IngestionArtifactBatch artifacts
    );

    /** Evidence and row/checkpoint persistence must share one transaction. */
    Mono<Void> persistRows(
        ClaimedJob job,
        IngestionContext context,
        List<IngestedRow> rows,
        IngestionArtifactBatch artifacts,
        Map<UUID, PushGoldenIsolationEvidence> evidenceByRevision
    );

    Mono<Long> countRows(UUID projectId, UUID runId);

}
