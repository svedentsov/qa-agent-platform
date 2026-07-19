package com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory;

import reactor.core.publisher.Mono;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.*;

/** Подтверждает, что решение действительно принято вошедшим в систему человеком на сервере. */
public interface ExploratoryHumanReviewVerifier {
    Mono<VerifiedHumanReview> verify(FindingPackage findings, HumanReviewClaim claim);
}
