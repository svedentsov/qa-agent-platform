package com.svedentsov.qa.pushquality.evaluatorquality.application;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import java.util.UUID;

/** Immutable normalized facts, with no prepare/claim/recover or other execution capabilities. */
public interface PushGoldenRecordedCallPort {
    Flux<PushGoldenInferenceHistoryEntry> history(UUID projectId, UUID datasetId, int limit, PushGoldenInferenceHistoryEntry.Boundary before);
    Mono<PushGoldenInferenceHistoryEntry> find(UUID projectId, UUID callId);
    Mono<byte[]> response(UUID projectId, UUID callId);
}
