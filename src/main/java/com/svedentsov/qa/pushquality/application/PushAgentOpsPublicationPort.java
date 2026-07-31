package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushAgentOpsScorecardAdapter.CanonicalRunDecision;
import com.svedentsov.qa.pushquality.application
        .PushAgentOpsScorecardAdapter.ScorecardProjection;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public interface PushAgentOpsPublicationPort {

    Mono<ClaimedPublication> claimNext(
            String leaseOwner,
            Duration leaseDuration
    );

    Mono<Boolean> renewLease(
            ClaimedPublication claim,
            Duration leaseDuration
    );

    Mono<PushWorkerLeaseMetricsPort.QueueSnapshot> queueSnapshot();

    Mono<Boolean> publish(
            ClaimedPublication claim,
            ScorecardProjection projection
    );

    Mono<Boolean> retryOrFail(
            ClaimedPublication claim,
            String failureCode,
            Duration retryDelay,
            int maxAttempts
    );

    record ClaimedPublication(
            UUID outboxId,
            UUID leaseToken,
            String leaseOwner,
            Instant leaseExpiresAt,
            int attemptCount,
            CanonicalRunDecision decision
    ) {

        public ClaimedPublication {
            Objects.requireNonNull(outboxId, "outboxId");
            Objects.requireNonNull(leaseToken, "leaseToken");
            if (leaseOwner == null || leaseOwner.isBlank()) {
                throw new IllegalArgumentException(
                        "leaseOwner is required"
                );
            }
            Objects.requireNonNull(leaseExpiresAt, "leaseExpiresAt");
            if (attemptCount < 1) {
                throw new IllegalArgumentException(
                        "attemptCount must be positive"
                );
            }
            Objects.requireNonNull(decision, "decision");
        }
    }
}
