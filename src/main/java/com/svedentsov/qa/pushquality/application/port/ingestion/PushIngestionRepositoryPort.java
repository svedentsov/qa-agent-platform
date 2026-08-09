package com.svedentsov.qa.pushquality.application.port.ingestion;

import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.IngestionArtifactBatch;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.IngestedRow;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.IngestionContext;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

/** Owns normalized-row ingestion persistence and checkpoint verification. */
public interface PushIngestionRepositoryPort {

    Mono<IngestionContext> loadContext(UUID projectId, UUID runId);

    default Mono<Boolean> verifyPersistedCorrection(
            IngestionContext context
    ) {
        return Mono.just(false);
    }

    default Mono<Void> persistRows(
            ClaimedJob job,
            IngestionContext context,
            List<IngestedRow> rows
    ) {
        return persistRows(
                job,
                context,
                rows,
                IngestionArtifactBatch.none()
        );
    }

    Mono<Void> persistRows(
            ClaimedJob job,
            IngestionContext context,
            List<IngestedRow> rows,
            IngestionArtifactBatch artifacts
    );

    Mono<Long> countRows(UUID projectId, UUID runId);

}
