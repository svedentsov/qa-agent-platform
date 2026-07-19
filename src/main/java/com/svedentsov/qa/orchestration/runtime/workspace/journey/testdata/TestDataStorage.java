package com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata;

import reactor.core.publisher.Mono;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.*;

/** Изолированное хранилище: помещение, выдача ограниченного доступа и фактическая очистка. */
public interface TestDataStorage {
    Mono<StorageClaim> store(StoreRequest request);

    Mono<IssuanceClaim> issue(IssuanceRequest request);

    Mono<CleanupClaim> cleanup(CleanupRequest request);
}
