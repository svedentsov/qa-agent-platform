package com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata;

import reactor.core.publisher.Mono;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.*;

/** Создаёт версионированные привязки набора к конкретным тестам и окружениям. */
@FunctionalInterface
public interface TestDataBinder {
    Mono<BindingClaim> bind(BindingRequest request);
}
