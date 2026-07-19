package com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata;

import reactor.core.publisher.Mono;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.*;

/** Проверяет схему, ограничения, качество, приватность, прямые идентификаторы и маскирование. */
@FunctionalInterface
public interface TestDataValidator {
    Mono<ValidationClaim> validate(ValidationRequest request);
}
