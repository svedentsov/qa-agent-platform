package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import reactor.core.publisher.Mono;

/** Создаёт проверяемый артефакт тестового кода для точного набора сценариев. */
public interface SecurityTestCodePort {

    Mono<SecurityJourneyContracts.GeneratedTestBundle> generate(
        SecurityJourneyContracts.DataScope scope,
        SecurityJourneyContracts.AuthoritativeSourceBundle sources,
        SecurityJourneyContracts.SecurityTestPlan plan
    );
}
