package com.svedentsov.qa.orchestration.runtime.delegation;

import reactor.core.publisher.Mono;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

public interface DurableDelegationStore {

    Mono<DelegationHandle> enqueue(DelegationCommand command);

    Mono<DelegationHandle> enqueue(DelegationAdmission admission);

    Mono<ParallelDelegationHandles> enqueueParallel(ParallelDelegationAdmission admission);

    Mono<DelegationHandle> find(UUID handleId);

    Mono<DelegationHandle> findByDelegationKey(String delegationKey);

    Mono<DelegationCommandSnapshot> findCommand(UUID handleId);

    Flux<DelegationHandle> list(UUID parentExecutionId, UUID sessionId, int limit);

    Flux<DelegationHandle> listParallelChildren(UUID groupHandleId);

    Mono<DelegationClaim> claimNext(String workerId, Instant now, Duration leaseDuration);

    Mono<DelegationClaim> claim(
            UUID handleId,
            String workerId,
            Instant now,
            Duration leaseDuration
    );

    Mono<DelegationClaim> reclaimExpired(
            UUID handleId,
            long expectedGeneration,
            DelegationRecoveryProof proof,
            String workerId,
            Instant now,
            Duration leaseDuration
    );

    Mono<DelegationReconciliationResult> reconcileExpired(Instant now, int limit);

    Mono<DelegationClaim> heartbeat(DelegationClaim claim, Instant now, Duration leaseDuration);

    Mono<Boolean> requestCancel(UUID handleId, String requestedBy, String reason, Instant now);

    Mono<DelegationCancellationResult> requestCancellation(
            UUID handleId,
            String requestedBy,
            String reason,
            Instant now
    );

    Mono<Boolean> acknowledgeCancellation(DelegationClaim claim, Instant now);

    Mono<DelegationResultCommit> commitResult(
            DelegationClaim claim,
            DelegationResultDraft result,
            Instant now
    );

    Mono<DelegationResultCommit> commitParallelGroupResult(
            UUID groupHandleId,
            long expectedOptimisticVersion,
            DelegationResultDraft result,
            Instant now
    );

    Mono<Boolean> escalate(DelegationClaim claim, String failureCode, String failureReason, Instant now);

    Mono<DelegationResult> findResult(UUID handleId);

    Mono<DelegationReentryClaim> claimReentry(String workerId, Instant now, Duration leaseDuration);

    Mono<DelegationReentryClaim> heartbeatReentry(
            DelegationReentryClaim claim,
            Instant now,
            Duration leaseDuration
    );

    Mono<Boolean> retryReentry(
            DelegationReentryClaim claim,
            Instant nextAvailableAt,
            String errorCode,
            String errorMessage,
            Instant now
    );

    Mono<Boolean> deliverReentryExactlyOnce(
            DelegationReentryClaim claim,
            DelegationLateResultDelivery delivery,
            Instant now
    );
}
