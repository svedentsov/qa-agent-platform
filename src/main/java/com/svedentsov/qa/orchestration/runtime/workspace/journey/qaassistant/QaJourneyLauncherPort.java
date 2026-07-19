package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import reactor.core.publisher.Mono;

public interface QaJourneyLauncherPort {

    Mono<QaAssistantContracts.OfficialRunHandle> start(
        QaAssistantContracts.StartRunRequest request
    );

    Mono<QaAssistantContracts.OfficialRunProgressClaim> fetchOfficialProgress(
        QaAssistantContracts.OfficialRunHandle handle
    );
}
