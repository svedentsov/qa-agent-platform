package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import reactor.core.publisher.Mono;

/** Находит тесты только вместе с типизированной причиной и проверяемыми доказательствами. */
public interface AffectedTestResolverPort {
    Mono<RegressionContracts.AffectedTestSet> resolve(
        RegressionContracts.DiffSnapshot snapshot,
        RegressionContracts.ChangeImpact impact
    );
}
