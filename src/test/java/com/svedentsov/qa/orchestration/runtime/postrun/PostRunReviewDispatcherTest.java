package com.svedentsov.qa.orchestration.runtime.postrun;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PostRunReviewDispatcherTest {

    private PostRunReviewService reviewService;
    private PostRunReviewBackpressureGuard backpressureGuard;
    private PostRunReviewDispatcher dispatcher;

    @BeforeEach
    void setUp() {
        reviewService = mock(PostRunReviewService.class);
        backpressureGuard = mock(PostRunReviewBackpressureGuard.class);
        dispatcher = new PostRunReviewDispatcher(reviewService, backpressureGuard);
        when(backpressureGuard.check()).thenReturn(Mono.empty());
    }

    @Test
    void onlyQueuesWorkForDurableWorker() {
        UUID trajectoryId = UUID.randomUUID();
        PostRunReviewRequest request = request(trajectoryId);
        PostRunReviewRecord review = record();
        when(reviewService.queue(request)).thenReturn(Mono.just(review));

        StepVerifier.create(dispatcher.dispatch(request))
                .expectNext(review)
                .verifyComplete();

        verify(backpressureGuard).check();
        verify(reviewService).queue(request);
    }

    @Test
    void backpressureFailurePreventsQueueMutation() {
        UUID trajectoryId = UUID.randomUUID();
        PostRunReviewRequest request = request(trajectoryId);
        when(backpressureGuard.check()).thenReturn(Mono.error(new IllegalStateException("queue is full")));

        StepVerifier.create(dispatcher.dispatch(request))
                .expectErrorMessage("queue is full")
                .verify();

        verifyNoInteractions(reviewService);
    }

    private PostRunReviewRequest request(UUID trajectoryId) {
        return new PostRunReviewRequest(
                trajectoryId,
                null,
                "tenant-a",
                UUID.randomUUID().toString(),
                "workspace-a",
                UUID.randomUUID().toString(),
                "TMS_WORKER",
                "mode_fp",
                "agent_runtime",
                false
        );
    }

    private PostRunReviewRecord record() {
        PostRunReviewRecord record = new PostRunReviewRecord();
        record.setId(UUID.randomUUID());
        record.setStatus(PostRunReviewStatus.QUEUED.name());
        return record;
    }
}
