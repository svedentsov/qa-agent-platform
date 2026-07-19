package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import reactor.core.publisher.Mono;

/** Неизменяемый журнал снимков J5. */
public interface SecurityJourneyRepository {

    Mono<SecurityJourneyContracts.SecurityJourneySnapshot> append(
        SecurityJourneyContracts.SecurityJourneySnapshot snapshot
    );
}
