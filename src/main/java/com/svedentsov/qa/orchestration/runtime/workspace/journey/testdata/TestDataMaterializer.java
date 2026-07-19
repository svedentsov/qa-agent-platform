package com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata;

import reactor.core.publisher.Mono;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.*;

/** Генерирует синтетику либо читает разрешённый источник в карантин, не возвращая строки в оркестратор. */
@FunctionalInterface
public interface TestDataMaterializer {
    Mono<MaterializationClaim> materialize(MaterializationRequest request);
}
