package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushReferenceContracts.BoundReferenceSnapshot;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts.PublishReferenceSnapshotCommand;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts.ReferenceSnapshot;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts.ReferenceSnapshotSummary;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Persistence boundary for immutable reference snapshots.
 */
public interface PushReferenceSnapshotPort {

    Mono<ReferenceSnapshot> publish(
        PublishReferenceSnapshotCommand command
    );

    Mono<ReferenceSnapshot> find(UUID projectId, UUID snapshotId);

    Flux<ReferenceSnapshotSummary> list(UUID projectId);

    Mono<BoundReferenceSnapshot> findBoundToRun(
        UUID projectId,
        UUID runId
    );

}
