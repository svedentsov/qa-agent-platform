package com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata;

import reactor.core.publisher.Mono;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.*;

/** Проверяет внешнюю квитанцию по её точному отпечатку; не принимает готовый флаг доверия. */
@FunctionalInterface
public interface TestDataEvidenceVerifier {
    Mono<ReceiptVerification> verify(ReceiptVerificationRequest request);
}
