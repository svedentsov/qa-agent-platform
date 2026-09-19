package com.svedentsov.qa.pushquality.evaluatorquality.application;

import reactor.core.publisher.Mono;

import java.util.UUID;

/** PostgreSQL boundary for the non-oracle, human source-intent fidelity gate. */
public interface PushGoldenSourceIntentFidelityPort {
    Mono<PushGoldenSourceIntentFidelity.Assessment> check(
        PushGoldenSourceIntentFidelity.Scope scope
    );

    /** Resolves the active, database-authorized human role; clients never supply it. */
    Mono<PushGoldenSourceIntentFidelity.ReviewerRole>
        findActiveLocalHumanReviewerRole(
            PushGoldenSourceIntentFidelity.Scope scope,
            UUID observerUserId
        );

    Mono<Void> record(
        PushGoldenSourceIntentFidelity.Observation observation
    );
}
