package com.svedentsov.qa.orchestration.runtime.postrun;

import com.svedentsov.qa.orchestration.improvement.contract.CompletedRunEvidenceQueryPort;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/** Repairs the best-effort trajectory-event gap by idempotently rebuilding missing queue rows. */
@Component
@RequiredArgsConstructor
class PostRunReviewReconciler {

    private final PostRunReviewWorkRepository workRepository;
    private final CompletedRunEvidenceQueryPort completedRunQuery;
    private final PostRunReviewTrajectoryRequestFactory requestFactory;
    private final PostRunReviewService reviewService;
    private final PostRunReviewProperties properties;

    public Mono<Long> reconcileOnce() {
        if (!properties.isEnabled() || !properties.isAsyncEnabled()) {
            return Mono.just(0L);
        }
        return workRepository.findUnreviewedTrajectoryIds(
                        properties.getReconciliationLookback(),
                        properties.getReconciliationBatchSize()
                )
                .concatMap(completedRunQuery::findById)
                .filter(trajectory -> !requestFactory.isNoAgentScheduledTrace(trajectory))
                .concatMap(trajectory -> reviewService.queue(requestFactory.fromTrajectory(trajectory)))
                .count();
    }
}
