package com.svedentsov.qa.orchestration.runtime.improvement.canary;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

interface CanaryRouteOutcomeStore {

    Mono<CanaryOperationalRecords.RouteOutcome> append(CanaryOperationalRecords.RouteOutcome outcome);

    Flux<CanaryOperationalRecords.RouteOutcome> findWindow(UUID planId, Instant recordedUntil);
}
