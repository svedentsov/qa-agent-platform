package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import reactor.core.publisher.Mono;

/** Нейтральная граница к ORCH-404: J2 не знает Git-сервис, путь worktree или способ получения diff. */
public interface RegressionScmPort {
    Mono<RegressionContracts.DiffSnapshot> freeze(RegressionContracts.ScmDiffRequest request);
}
