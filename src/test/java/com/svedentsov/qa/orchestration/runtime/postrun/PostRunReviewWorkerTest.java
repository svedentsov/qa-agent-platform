package com.svedentsov.qa.orchestration.runtime.postrun;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PostRunReviewWorkerTest {

    private PostRunReviewWorkRepository workRepository;
    private PostRunReviewService reviewService;
    private PostRunReviewRunner runner;
    private PostRunReviewReconciler reconciler;
    private PostRunReviewProperties properties;
    private PostRunReviewWorker worker;

    @BeforeEach
    void setUp() {
        workRepository = mock(PostRunReviewWorkRepository.class);
        reviewService = mock(PostRunReviewService.class);
        runner = mock(PostRunReviewRunner.class);
        reconciler = mock(PostRunReviewReconciler.class);
        properties = new PostRunReviewProperties();
        properties.setEnabled(true);
        properties.setAsyncEnabled(true);
        properties.setWorkerId("post-run-test-worker");
        properties.setReconciliationBatchSize(17);
        worker = new PostRunReviewWorker(workRepository, reviewService, runner, reconciler, properties);
    }

    @Test
    void recoversReconcilesAndProcessesOneClaim() {
        UUID reviewId = UUID.randomUUID();
        PostRunReviewClaim claim = new PostRunReviewClaim(
                reviewId, 4L, UUID.randomUUID(), "post-run-test-worker",
                Instant.now().plusSeconds(60), 1
        );
        PostRunReviewRecord review = new PostRunReviewRecord();
        review.setId(reviewId);
        review.setGeneration(4L);
        PostRunReviewRecord completed = new PostRunReviewRecord();
        completed.setId(reviewId);
        completed.setStatus(PostRunReviewStatus.COMPLETED.name());

        when(workRepository.recoverExpiredLeases(17)).thenReturn(Mono.just(0L));
        when(reconciler.reconcileOnce()).thenReturn(Mono.just(1L));
        when(workRepository.claimNext("post-run-test-worker", properties.getLeaseTtl()))
                .thenReturn(Mono.just(claim));
        when(reviewService.get(reviewId)).thenReturn(Mono.just(review));
        when(runner.runClaim(claim, review)).thenReturn(Mono.just(completed));

        StepVerifier.create(worker.pollOnce())
                .expectNext(PostRunReviewWorkerOutcome.HANDLED)
                .verifyComplete();

        verify(workRepository).recoverExpiredLeases(17);
        verify(reconciler).reconcileOnce();
        verify(runner).runClaim(claim, review);
    }

    @Test
    void returnsIdleWhenNoReadyWorkExists() {
        when(workRepository.recoverExpiredLeases(17)).thenReturn(Mono.just(0L));
        when(reconciler.reconcileOnce()).thenReturn(Mono.just(0L));
        when(workRepository.claimNext("post-run-test-worker", properties.getLeaseTtl()))
                .thenReturn(Mono.empty());

        StepVerifier.create(worker.pollOnce())
                .expectNext(PostRunReviewWorkerOutcome.IDLE)
                .verifyComplete();
    }
}
