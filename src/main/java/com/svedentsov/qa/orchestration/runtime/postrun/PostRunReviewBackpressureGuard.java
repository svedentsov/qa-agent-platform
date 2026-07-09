package com.svedentsov.qa.orchestration.runtime.postrun;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/**
 * Описывает вложенный компонент Post Run Review Backpressure Guard, используемый в контуре post-run анализа agent runtime.
 */
@Component
@RequiredArgsConstructor
public class PostRunReviewBackpressureGuard {

    private final PostRunReviewRepository repository;
    private final PostRunReviewProperties properties;

    public Mono<Void> check() {
        if (!properties.isCircuitBreakerEnabled()) {
            return Mono.empty();
        }
        return repository.countByStatus(PostRunReviewStatus.QUEUED.name())
                .defaultIfEmpty(0L)
                .flatMap(queued -> {
                    if (queued >= Math.max(1, properties.getMaxQueuedReviews())) {
                        return Mono.error(new IllegalStateException("post_run_review_queue_backpressure"));
                    }
                    return repository.countByStatus(PostRunReviewStatus.FAILED_RETRYABLE.name())
                            .defaultIfEmpty(0L)
                            .flatMap(failedRetryable -> {
                                if (failedRetryable >= Math.max(1, properties.getMaxFailedRetryableReviews())) {
                                    return Mono.error(new IllegalStateException("post_run_review_failure_circuit_open"));
                                }
                                return Mono.empty();
                            });
                });
    }
}
