package com.svedentsov.qa.orchestration.runtime.admission;

import reactor.core.publisher.Mono;

import java.time.Instant;

/** Authoritative deployment clock used for cross-replica lease decisions. */
interface RuntimeAdmissionDatabaseClock {

    Mono<Instant> now();
}
