package com.svedentsov.qa.orchestration.runtime.workspace.journey.defect;

import reactor.core.publisher.Mono;

/**
 * Доверенная граница к официальному API системы прогонов.
 */
public interface OfficialTestRunGateway {

    Mono<DefectJourneyContracts.AuthoritativeRun> fetchOfficial(
        DefectJourneyContracts.RunLocator locator
    );

    Mono<DefectJourneyContracts.RunStartHandle> startReproduction(
        DefectJourneyContracts.RunStartRequest request
    );

    Mono<DefectJourneyContracts.RunStartHandle> startRetest(
        DefectJourneyContracts.RunStartRequest request
    );
}
