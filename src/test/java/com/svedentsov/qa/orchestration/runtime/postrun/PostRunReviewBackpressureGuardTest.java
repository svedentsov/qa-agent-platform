package com.svedentsov.qa.orchestration.runtime.postrun;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PostRunReviewBackpressureGuardTest {

    private PostRunReviewRepository repository;
    private PostRunReviewProperties properties;
    private PostRunReviewBackpressureGuard guard;

    @BeforeEach
    void setUp() {
        repository = mock(PostRunReviewRepository.class);
        properties = new PostRunReviewProperties();
        properties.setMaxQueuedReviews(2);
        properties.setMaxFailedRetryableReviews(2);
        guard = new PostRunReviewBackpressureGuard(repository, properties);
    }

    @Test
    void allowsDispatchWhenQueueAndFailuresAreBelowThresholds() {
        when(repository.countByStatus(PostRunReviewStatus.QUEUED.name())).thenReturn(Mono.just(1L));
        when(repository.countByStatus(PostRunReviewStatus.FAILED_RETRYABLE.name())).thenReturn(Mono.just(1L));

        StepVerifier.create(guard.check())
                .verifyComplete();
    }

    @Test
    void blocksDispatchWhenQueuedThresholdIsReached() {
        when(repository.countByStatus(PostRunReviewStatus.QUEUED.name())).thenReturn(Mono.just(2L));

        StepVerifier.create(guard.check())
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("post_run_review_queue_backpressure"))
                .verify();
    }

    @Test
    void opensCircuitWhenRetryableFailuresReachThreshold() {
        when(repository.countByStatus(PostRunReviewStatus.QUEUED.name())).thenReturn(Mono.just(0L));
        when(repository.countByStatus(PostRunReviewStatus.FAILED_RETRYABLE.name())).thenReturn(Mono.just(2L));

        StepVerifier.create(guard.check())
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("post_run_review_failure_circuit_open"))
                .verify();
    }

    @Test
    void canBeDisabledForTestsOrEmergencyRollout() {
        properties.setCircuitBreakerEnabled(false);

        StepVerifier.create(guard.check())
                .verifyComplete();
    }
}
