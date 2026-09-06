package com.svedentsov.qa.pushquality.application;

import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Internal database-clock ownership. A lease never grants model or publication authority. */
public interface PushEvaluatorTestWorkPort {
    Mono<Lease> claimNext(String owner,Duration duration);
    Mono<Boolean> renew(Lease lease,Duration duration);
    Mono<Void> release(Lease lease);
    Mono<PushEvaluatorTestRunPort.Snapshot> requireOwned(Lease lease);
    /** Resume the original RUNNING item before claiming another QUEUED item. */
    Mono<PushEvaluatorTestRunPort.SelectedItem> nextItem(Lease lease);

    record Lease(UUID projectId,UUID runId,String owner,UUID token,Instant claimedAt,Instant expiresAt) {
        public Lease {
            Objects.requireNonNull(projectId); Objects.requireNonNull(runId); Objects.requireNonNull(token);
            owner=PushEvaluatorTestWorkPort.owner(owner);
            Objects.requireNonNull(claimedAt); Objects.requireNonNull(expiresAt);
            if (!expiresAt.isAfter(claimedAt)) throw new IllegalArgumentException("A bounded worker lease is required");
        }
    }
    static String owner(String value) {
        if (value==null || !value.matches("[a-zA-Z0-9._:-]{1,160}")) throw new IllegalArgumentException("A bounded worker identity is required");
        return value;
    }
    static Duration duration(Duration value) {
        if (value==null || value.compareTo(Duration.ofSeconds(30))<0 || value.compareTo(Duration.ofMinutes(5))>0) {
            throw new IllegalArgumentException("Diagnostic lease must be between 30 and 300 seconds");
        }
        return value;
    }
}
