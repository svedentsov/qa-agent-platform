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

class PostRunReviewOrchestratorTest {

    private PostRunReviewDispatcher dispatcher;
    private PostRunReviewRunner runner;
    private PostRunReviewOrchestrator orchestrator;

    @BeforeEach
    void setUp() {
        dispatcher = mock(PostRunReviewDispatcher.class);
        runner = mock(PostRunReviewRunner.class);
        orchestrator = new PostRunReviewOrchestrator(dispatcher, runner);
    }

    @Test
    void runsReviewWhenDispatcherLeavesQueuedRecord() {
        PostRunReviewRequest request = request();
        PostRunReviewRecord queued = record(PostRunReviewStatus.QUEUED);
        PostRunReviewRecord completed = record(PostRunReviewStatus.COMPLETED);
        when(dispatcher.dispatch(request)).thenReturn(Mono.just(queued));
        when(runner.run(queued)).thenReturn(Mono.just(completed));

        StepVerifier.create(orchestrator.dispatchAndRun(request))
                .expectNext(completed)
                .verifyComplete();

        verify(runner).run(queued);
    }

    @Test
    void doesNotRunTerminalDispatcherResult() {
        PostRunReviewRequest request = request();
        PostRunReviewRecord noOp = record(PostRunReviewStatus.COMPLETED);
        when(dispatcher.dispatch(request)).thenReturn(Mono.just(noOp));

        StepVerifier.create(orchestrator.dispatchAndRun(request))
                .expectNext(noOp)
                .verifyComplete();

        verifyNoInteractions(runner);
    }

    private PostRunReviewRequest request() {
        return new PostRunReviewRequest(
                UUID.randomUUID(),
                null,
                "tenant-a",
                "project-a",
                "workspace-a",
                UUID.randomUUID().toString(),
                "TMS_WORKER",
                "mode_fp",
                "agent_runtime",
                false
        );
    }

    private PostRunReviewRecord record(PostRunReviewStatus status) {
        PostRunReviewRecord record = new PostRunReviewRecord();
        record.setId(UUID.randomUUID());
        record.setStatus(status.name());
        return record;
    }
}
