package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import reactor.core.publisher.Mono;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseContracts.*;

/** Проверяет серверную подпись обзора базового решения, не позволяя изменить результат. */
public interface ReleaseGateReviewVerifier {
    Mono<VerifiedDecisionReview> verify(ReleaseGateDecision decision, DecisionReviewClaim claim);
}
