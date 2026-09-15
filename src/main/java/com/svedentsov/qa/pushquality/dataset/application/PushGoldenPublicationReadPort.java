package com.svedentsov.qa.pushquality.dataset.application;

import reactor.core.publisher.Mono;
import java.time.Instant;
import java.util.UUID;

/** Current publication facts, not a projection of the retired decision/manifest workflow. */
public interface PushGoldenPublicationReadPort {
    record Publication(UUID id, String state, UUID candidateDatasetId, UUID candidateRevisionId,
        UUID evaluatorVersionId, UUID controlDatasetId, UUID controlRevisionId, UUID controlRunId,
        String decision, String failureCode, UUID releasedRevisionId, Instant updatedAt) { }
    record Control(UUID id, UUID preparationRunId, String state, int preparedItems, int requiredItems,
        UUID datasetId, UUID revisionId, UUID testRunId, Integer completedItems,
        String failureCode, Instant updatedAt) { }
    record View(UUID projectId, UUID datasetId, String evaluatorCode, String datasetStatus,
        UUID publishedDatasetId, UUID publishedRevisionId, Publication publication, Control control) { }
    Mono<View> find(UUID projectId, UUID datasetId);
}
