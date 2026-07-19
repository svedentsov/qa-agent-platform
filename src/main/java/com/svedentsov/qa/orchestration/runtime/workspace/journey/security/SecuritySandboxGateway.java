package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import reactor.core.publisher.Mono;

/** Запускает SAST и сценарии в разрешённой песочнице и повторно читает официальный результат. */
public interface SecuritySandboxGateway {

    Mono<SecurityJourneyContracts.SecurityExecutionHandle> start(
        SecurityJourneyContracts.SecurityExecutionRequest request
    );

    Mono<SecurityJourneyContracts.AuthoritativeSecurityExecution> fetchOfficial(
        SecurityJourneyContracts.SecurityExecutionHandle handle
    );
}
