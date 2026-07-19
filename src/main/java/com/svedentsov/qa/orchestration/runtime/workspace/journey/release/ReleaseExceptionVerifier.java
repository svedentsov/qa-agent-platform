package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import reactor.core.publisher.Mono;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseContracts.*;

/** Проверяет полномочия и подписи ограниченного временного разрешения. */
public interface ReleaseExceptionVerifier {
    Mono<VerifiedReleaseException> verify(
        ReleaseEvidenceSnapshot snapshot,
        ReleaseGateDecision originalDecision,
        ReleaseExceptionClaim claim
    );
}
