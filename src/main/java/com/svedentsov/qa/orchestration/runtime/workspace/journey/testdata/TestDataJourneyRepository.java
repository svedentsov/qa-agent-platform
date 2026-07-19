package com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata;

import reactor.core.publisher.Mono;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.*;

/** Неизменяемое хранилище документов J6. */
public interface TestDataJourneyRepository {
    <T extends LifecycleDocument> Mono<T> append(T document);

    /** Подтверждает, что переданный неизменяемый документ уже находится в доверенном хранилище. */
    Mono<Void> requireStored(LifecycleDocument document);
}
