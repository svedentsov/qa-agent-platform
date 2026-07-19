package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import reactor.core.publisher.Mono;

import java.util.Optional;

/** Источник эталона для измерения recall/precision. Пустой ответ является явным отсутствием эталона. */
public interface RegressionOraclePort {
    Mono<Optional<RegressionContracts.SelectionOracle>> find(RegressionContracts.DiffSnapshot snapshot);
}
