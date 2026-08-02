package com.svedentsov.qa.pushquality.application.port.worker;

import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort.QueueSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.StageOutcome;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;

/** Owns the fenced evaluation-work queue. */
public interface PushEvaluationWorkPort {

    Mono<ClaimedJob> claimNext(
            String leaseOwner,
            Instant now,
            Duration leaseDuration
    );

    Mono<QueueSnapshot> queueSnapshot();

    Mono<Instant> databaseTime();

    Mono<Boolean> renewLease(
            ClaimedJob job,
            Instant now,
            Duration leaseDuration
    );

    Mono<Boolean> advance(
            ClaimedJob job,
            StageOutcome outcome,
            RunStatus nextStatus,
            Instant occurredAt
    );

    Mono<Boolean> retry(
            ClaimedJob job,
            String failureCode,
            Duration retryDelay
    );

    Mono<Boolean> fail(
            ClaimedJob job,
            String failureCode,
            Instant occurredAt
    );
}
