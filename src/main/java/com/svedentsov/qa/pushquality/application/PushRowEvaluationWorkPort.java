package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .Completion;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .RetrySchedule;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;

/**
 * Fenced worker boundary for row-evaluation queue and lease transitions.
 */
public interface PushRowEvaluationWorkPort {

    Mono<ClaimedJob> claimNext(
            String leaseOwner,
            Instant claimedAt,
            Duration leaseDuration
    );

    Mono<Boolean> renewLease(
            ClaimedJob job,
            Instant renewedAt,
            Duration leaseDuration
    );

    Mono<Boolean> complete(ClaimedJob job, Completion completion);

    Mono<Boolean> scheduleRetry(
            ClaimedJob job,
            RetrySchedule schedule
    );

    Mono<Boolean> fail(
            ClaimedJob job,
            String failureCode,
            Instant failedAt
    );

    Mono<PushWorkerLeaseMetricsPort.QueueSnapshot> queueSnapshot();
}
