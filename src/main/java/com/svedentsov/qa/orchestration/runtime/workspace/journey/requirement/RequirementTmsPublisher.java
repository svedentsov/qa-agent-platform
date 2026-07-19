package com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement;

import reactor.core.publisher.Mono;

/** Sends the exact idempotent request and returns only a real TMS server confirmation. */
@FunctionalInterface
public interface RequirementTmsPublisher {

    Mono<RequirementJourneyContracts.TmsServerConfirmation> publish(
            RequirementJourneyContracts.PublicationRequest request
    );
}
