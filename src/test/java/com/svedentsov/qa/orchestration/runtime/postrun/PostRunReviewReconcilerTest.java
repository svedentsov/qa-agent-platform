package com.svedentsov.qa.orchestration.runtime.postrun;

import com.svedentsov.qa.orchestration.improvement.contract.CompletedRunEvidence;
import com.svedentsov.qa.orchestration.improvement.contract.CompletedRunEvidenceQueryPort;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PostRunReviewReconcilerTest {

    @Test
    void queuesTrajectoryWhoseSavedEventWasLost() {
        PostRunReviewWorkRepository workRepository = mock(PostRunReviewWorkRepository.class);
        CompletedRunEvidenceQueryPort completedRunQuery = mock(CompletedRunEvidenceQueryPort.class);
        PostRunReviewTrajectoryRequestFactory requestFactory = mock(PostRunReviewTrajectoryRequestFactory.class);
        PostRunReviewService reviewService = mock(PostRunReviewService.class);
        PostRunReviewProperties properties = new PostRunReviewProperties();
        properties.setEnabled(true);
        properties.setAsyncEnabled(true);
        properties.setReconciliationBatchSize(23);
        PostRunReviewReconciler reconciler = new PostRunReviewReconciler(
                workRepository, completedRunQuery, requestFactory, reviewService, properties
        );
        UUID trajectoryId = UUID.randomUUID();
        CompletedRunEvidence trajectory = new CompletedRunEvidence(
                trajectoryId,
                null,
                UUID.randomUUID(),
                "AGENT",
                "COMPLETED",
                0,
                "",
                false,
                "user_hash",
                "assistant_hash",
                Instant.parse("2026-01-01T00:00:00Z"),
                List.of(),
                "REAL",
                "VERIFIED",
                "integrity_hash",
                false,
                true,
                null,
                null,
                Map.of()
        );
        PostRunReviewRequest request = new PostRunReviewRequest(
                trajectoryId, null, null, null, null, null, null, "", "agent_runtime", false
        );
        PostRunReviewRecord queued = new PostRunReviewRecord();
        queued.setId(UUID.randomUUID());
        queued.setStatus(PostRunReviewStatus.QUEUED.name());

        when(workRepository.findUnreviewedTrajectoryIds(properties.getReconciliationLookback(), 23))
                .thenReturn(Flux.just(trajectoryId));
        when(completedRunQuery.findById(trajectoryId)).thenReturn(Mono.just(trajectory));
        when(requestFactory.isNoAgentScheduledTrace(trajectory)).thenReturn(false);
        when(requestFactory.fromTrajectory(trajectory)).thenReturn(request);
        when(reviewService.queue(request)).thenReturn(Mono.just(queued));

        StepVerifier.create(reconciler.reconcileOnce())
                .expectNext(1L)
                .verifyComplete();

        verify(reviewService).queue(request);
    }
}
