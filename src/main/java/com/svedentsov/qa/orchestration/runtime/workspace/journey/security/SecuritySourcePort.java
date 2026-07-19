package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import reactor.core.publisher.Mono;

/** Нейтральная граница к версионированным OpenAPI и исходному коду. */
public interface SecuritySourcePort {

    Mono<SecurityJourneyContracts.AuthoritativeSourceBundle> fetch(
        SecurityJourneyContracts.SourceRequest request
    );
}
