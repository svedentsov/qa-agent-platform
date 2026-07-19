package com.svedentsov.qa.orchestration.runtime.improvement.canary;

import reactor.core.publisher.Mono;

import static com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryContracts.*;

/** Нейтральная граница результата ORCH-502 без зависимости от его реализации. */
public interface LearningEvaluationResultPort {

    Mono<EvaluationReadResult> read(EvaluationQuery query);
}
