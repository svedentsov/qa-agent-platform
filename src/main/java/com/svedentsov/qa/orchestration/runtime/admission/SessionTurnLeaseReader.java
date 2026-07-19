package com.svedentsov.qa.orchestration.runtime.admission;

import reactor.core.publisher.Mono;

import java.util.UUID;

/** Minimal read port exposed to session projection recovery. */
public interface SessionTurnLeaseReader {

    Mono<SessionTurnLease> findActive(UUID sessionId);
}
