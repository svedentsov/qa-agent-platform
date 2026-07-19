package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Optional;

/** Explicitly reports that no verified quality reference set is configured. */
@Component
public final class NoVerifiedRegressionOracleAdapter implements RegressionOraclePort {

    @Override
    public Mono<Optional<RegressionContracts.SelectionOracle>> find(
            RegressionContracts.DiffSnapshot snapshot
    ) {
        return Mono.just(Optional.empty());
    }
}
