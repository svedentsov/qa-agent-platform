package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import reactor.core.publisher.Mono;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.AuthoritativeSecurityExecution;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.SecurityExecutionHandle;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.SecurityExecutionRequest;

/**
 * Real isolated runner behind the durable boundary.
 * Implementations MUST deduplicate {@link SecurityExecutionRequest#idempotencyKey()} durably.
 */
public interface SecuritySandboxExecutionPort {

    Mono<SecurityExecutionHandle> startIdempotent(SecurityExecutionRequest request);

    Mono<AuthoritativeSecurityExecution> fetchOfficial(SecurityExecutionHandle handle);
}
