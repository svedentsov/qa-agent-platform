package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .Completion;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .CreateCommand;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .EvaluationMode;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .ReplayQuery;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .Resource;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .RetryCommand;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .RetrySchedule;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts
        .RowEvaluationStatus;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;

/**
 * Narrow infrastructure roles composed by the row-evaluation unit of work.
 */
final class PushRowEvaluationPersistenceStores {

    private PushRowEvaluationPersistenceStores() {
    }

    interface CommandLedgerStore {

        Mono<Resource> findReplay(ReplayQuery query);

        Mono<Resource> create(CreateCommand command);

        Mono<Resource> retry(RetryCommand command);
    }

    interface LeaseStore {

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
    }

    interface CompletionFactWriter {

        Mono<Boolean> complete(ClaimedJob job, Completion completion);
    }

    interface ProjectionWriter {

        Mono<Boolean> scheduleRetry(
                ClaimedJob job,
                RetrySchedule schedule
        );

        Mono<Boolean> fail(
                ClaimedJob job,
                String failureCode,
                Instant failedAt
        );
    }

    interface AuditOutboxWriter {

        Mono<Void> started(
                CreateCommand command,
                java.util.UUID rowEvaluationId,
                java.util.UUID commandId,
                int revisionNumber,
                java.util.UUID parentEvaluationId,
                String contentHash,
                RowEvaluationStatus previousStatus
        );

        Mono<Void> retryRequested(
                RetryCommand command,
                java.util.UUID commandId,
                int nextAttempt,
                Instant occurredAt,
                RowEvaluationStatus previousStatus
        );

        Mono<Void> completed(
                ClaimedJob job,
                Completion completion,
                String humanInitiatorId,
                EvaluationMode previousMode,
                RowEvaluationStatus previousStatus
        );

        Mono<Void> failed(
                ClaimedJob job,
                String failureCode,
                Instant failedAt,
                String humanInitiatorId,
                EvaluationMode previousMode,
                RowEvaluationStatus previousStatus
        );
    }

    interface ReadStore {

        Mono<PushWorkerLeaseMetricsPort.QueueSnapshot> queueSnapshot();
    }
}
