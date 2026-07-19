package com.svedentsov.qa.orchestration.runtime.admission;

import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

interface SessionTurnLeaseStore extends SessionTurnLeaseReader {

    Mono<SessionTurnLease> acquire(
            UUID sessionId,
            UUID workId,
            RuntimeWorkClass workClass,
            String ownerId,
            UUID claimToken,
            Instant now,
            Instant expiresAt
    );

    Mono<SessionTurnLease> renew(
            UUID sessionId,
            RuntimeLeaseFence fence,
            Instant now,
            Instant expiresAt
    );

    Mono<SessionTurnLease> requestCancel(
            UUID sessionId,
            RuntimeLeaseFence fence,
            Instant now,
            String reason
    );

    Mono<Boolean> release(UUID sessionId, RuntimeLeaseFence fence, Instant now);

    Mono<Long> reconcileExpired(Instant now, int limit);

}
