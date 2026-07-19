package com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory;

import reactor.core.publisher.Mono;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.*;

/** Хранилище только на добавление; точный повтор возвращает исходный результат. */
public interface ExploratoryJourneyRepository {
    Mono<ExplorationPlan> appendPlan(ExplorationPlan plan);

    Mono<ExplorationRun> appendRun(ExplorationRun run);

    Mono<FindingPackage> appendFindings(FindingPackage findings);

    Mono<VerifiedHumanReview> appendHumanReview(VerifiedHumanReview review);
}
