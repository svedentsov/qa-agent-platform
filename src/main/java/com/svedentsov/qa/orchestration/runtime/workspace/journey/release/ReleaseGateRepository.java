package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import reactor.core.publisher.Mono;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseContracts.*;

/** Хранилище только на добавление; снимок и базовое решение записываются атомарно. */
public interface ReleaseGateRepository {
    Mono<ReleaseGateAssessment> appendAssessment(ReleaseGateAssessment assessment);

    Mono<VerifiedDecisionReview> appendReview(VerifiedDecisionReview review);

    Mono<VerifiedReleaseException> appendException(VerifiedReleaseException exception);
}
