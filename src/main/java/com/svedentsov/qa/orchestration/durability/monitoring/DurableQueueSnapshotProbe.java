package com.svedentsov.qa.orchestration.durability.monitoring;

import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueName;
import reactor.core.publisher.Mono;

import java.time.Instant;

/** Domain-owned read-only adapter for one durable queue. */
public interface DurableQueueSnapshotProbe {

    DurableQueueName queue();

    Mono<DurableQueueInspection> inspect(Instant observedAt);
}
