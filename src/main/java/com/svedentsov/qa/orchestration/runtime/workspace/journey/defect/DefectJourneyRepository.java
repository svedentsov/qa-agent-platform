package com.svedentsov.qa.orchestration.runtime.workspace.journey.defect;

import reactor.core.publisher.Mono;

/**
 * Неизменяемый журнал снимков J3.
 */
public interface DefectJourneyRepository {

    Mono<DefectJourneyContracts.JourneySnapshot> append(
        DefectJourneyContracts.JourneySnapshot snapshot
    );
}
