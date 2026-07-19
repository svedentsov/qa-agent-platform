package com.svedentsov.qa.orchestration.runtime.postrun;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.UUID;

/** Claims one durable review per poll. Lease heartbeat is owned by the runner. */
@Service
@RequiredArgsConstructor
class PostRunReviewWorker {

    private final PostRunReviewWorkRepository workRepository;
    private final PostRunReviewService reviewService;
    private final PostRunReviewRunner runner;
    private final PostRunReviewReconciler reconciler;
    private final PostRunReviewProperties properties;
    private final String generatedWorkerId = "post-run-worker-" + UUID.randomUUID();

    public Mono<PostRunReviewWorkerOutcome> pollOnce() {
        if (!properties.isEnabled() || !properties.isAsyncEnabled()) {
            return Mono.just(PostRunReviewWorkerOutcome.IDLE);
        }
        return workRepository.recoverExpiredLeases(properties.getReconciliationBatchSize())
                .then(reconciler.reconcileOnce())
                .then(workRepository.claimNext(workerId(), properties.getLeaseTtl()))
                .flatMap(claim -> reviewService.get(claim.reviewId())
                        .flatMap(review -> runner.runClaim(claim, review))
                        .thenReturn(PostRunReviewWorkerOutcome.HANDLED))
                .defaultIfEmpty(PostRunReviewWorkerOutcome.IDLE);
    }

    String workerId() {
        String configured = properties.getWorkerId();
        return configured == null || configured.isBlank() ? generatedWorkerId : configured.trim();
    }
}
