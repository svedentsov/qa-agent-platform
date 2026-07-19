package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import reactor.core.publisher.Mono;

/**
 * Граница внешнего CI. fetchAuthoritative обязан повторно читать завершённый прогон из API CI,
 * а не возвращать неподтверждённый ответ запуска или данные worker-а.
 */
public interface RegressionCiGateway {
    /** Hash of the actual provider, command policy, timeout and execution environment contract. */
    String configurationHash();

    Mono<RegressionContracts.CiRunHandle> start(RegressionContracts.CiRunRequest request);

    Mono<RegressionContracts.AuthoritativeCiRun> fetchAuthoritative(RegressionContracts.CiRunHandle handle);
}
