package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import reactor.core.publisher.Mono;

/** Типизированная граница анализатора влияния; свободный текст не завершает стадию. */
public interface RegressionImpactAnalyzerPort {
    Mono<RegressionContracts.ChangeImpact> analyze(RegressionContracts.DiffSnapshot snapshot);
}
