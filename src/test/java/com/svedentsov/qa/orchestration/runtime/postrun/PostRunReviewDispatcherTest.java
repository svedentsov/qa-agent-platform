package com.svedentsov.qa.orchestration.runtime.postrun;

import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectory;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PostRunReviewDispatcherTest {

    private PostRunReviewService reviewService;
    private AgentRuntimeTrajectoryRepository trajectoryRepository;
    private PostRunEvidenceAssembler evidenceAssembler;
    private PostRunDeterministicPrefilter prefilter;
    private PostRunReviewBackpressureGuard backpressureGuard;
    private PostRunReviewDispatcher dispatcher;

    @BeforeEach
    void setUp() {
        reviewService = mock(PostRunReviewService.class);
        trajectoryRepository = mock(AgentRuntimeTrajectoryRepository.class);
        evidenceAssembler = mock(PostRunEvidenceAssembler.class);
        prefilter = mock(PostRunDeterministicPrefilter.class);
        backpressureGuard = mock(PostRunReviewBackpressureGuard.class);
        dispatcher = new PostRunReviewDispatcher(reviewService, trajectoryRepository, evidenceAssembler, prefilter, backpressureGuard);
        when(backpressureGuard.check()).thenReturn(Mono.empty());
    }

    @Test
    void completesNoOpWhenPrefilterFindsBoringSuccess() {
        UUID trajectoryId = UUID.randomUUID();
        PostRunReviewRequest request = request(trajectoryId);
        PostRunReviewRecord review = record();
        AgentRuntimeTrajectory trajectory = trajectory(trajectoryId);
        PostRunEvidencePackage evidence = evidence(trajectoryId, List.of());
        when(reviewService.queue(request)).thenReturn(Mono.just(review));
        when(trajectoryRepository.findById(trajectoryId)).thenReturn(Mono.just(trajectory));
        when(evidenceAssembler.assemble(trajectory, request)).thenReturn(evidence);
        when(evidenceAssembler.evidenceSummary(evidence)).thenReturn("summary");
        when(prefilter.evaluate(evidence)).thenReturn(PostRunPrefilterResult.noOp("boring_success_no_signal"));
        when(reviewService.complete(review.getId(), PostRunReviewOutcome.NO_OP, "summary", "[]"))
                .thenReturn(Mono.just(review));

        StepVerifier.create(dispatcher.dispatch(request))
                .expectNext(review)
                .verifyComplete();

        verify(reviewService).complete(review.getId(), PostRunReviewOutcome.NO_OP, "summary", "[]");
    }

    @Test
    void leavesSignaledReviewQueuedWithEvidenceAttached() {
        UUID trajectoryId = UUID.randomUUID();
        PostRunReviewRequest request = request(trajectoryId);
        PostRunReviewRecord review = record();
        AgentRuntimeTrajectory trajectory = trajectory(trajectoryId);
        PostRunEvidencePackage evidence = evidence(trajectoryId, List.of(PostRunReviewSignal.DENIED_BY_MODE));
        when(reviewService.queue(request)).thenReturn(Mono.just(review));
        when(trajectoryRepository.findById(trajectoryId)).thenReturn(Mono.just(trajectory));
        when(evidenceAssembler.assemble(trajectory, request)).thenReturn(evidence);
        when(evidenceAssembler.evidenceSummary(evidence)).thenReturn("summary");
        when(prefilter.evaluate(evidence)).thenReturn(PostRunPrefilterResult.reviewRequired("signals_present"));
        when(reviewService.attachEvidence(review.getId(), "summary")).thenReturn(Mono.just(review));

        StepVerifier.create(dispatcher.dispatch(request))
                .expectNext(review)
                .verifyComplete();

        verify(reviewService).attachEvidence(review.getId(), "summary");
    }

    @Test
    void failsReviewWhenTrajectoryIsMissing() {
        UUID trajectoryId = UUID.randomUUID();
        PostRunReviewRequest request = request(trajectoryId);
        PostRunReviewRecord review = record();
        when(reviewService.queue(request)).thenReturn(Mono.just(review));
        when(trajectoryRepository.findById(trajectoryId)).thenReturn(Mono.empty());
        when(reviewService.fail(
                review.getId(),
                PostRunReviewFailureTypes.TRAJECTORY_NOT_FOUND,
                "Trajectory not found: " + trajectoryId,
                false
        )).thenReturn(Mono.just(review));

        StepVerifier.create(dispatcher.dispatch(request))
                .verifyComplete();

        verify(reviewService).fail(
                review.getId(),
                PostRunReviewFailureTypes.TRAJECTORY_NOT_FOUND,
                "Trajectory not found: " + trajectoryId,
                false
        );
        verifyNoInteractions(evidenceAssembler, prefilter);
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

    private AgentRuntimeTrajectory trajectory(UUID trajectoryId) {
        AgentRuntimeTrajectory trajectory = new AgentRuntimeTrajectory();
        trajectory.setId(trajectoryId);
        trajectory.setStatus("COMPLETED");
        return trajectory;
    }

    private PostRunEvidencePackage evidence(UUID trajectoryId, List<PostRunReviewSignal> signals) {
        return new PostRunEvidencePackage(
                trajectoryId,
                null,
                "agent_runtime",
                "COMPLETED",
                false,
                "final",
                1,
                "AGENT",
                "TMS_WORKER",
                "mode_fp",
                List.of("agent_runtime_final_answer"),
                List.of(),
                signals,
                Map.of()
        );
    }

    private PostRunReviewRecord record() {
        PostRunReviewRecord record = new PostRunReviewRecord();
        record.setId(UUID.randomUUID());
        record.setStatus(PostRunReviewStatus.QUEUED.name());
        return record;
    }
}
