package com.svedentsov.qa.orchestration.runtime.postrun;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectory;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PostRunReviewRunnerTest {

    private PostRunReviewService reviewService;
    private AgentRuntimeTrajectoryRepository trajectoryRepository;
    private PostRunEvidenceAssembler evidenceAssembler;
    private PostRunLearningReviewer reviewer;
    private PostRunCandidateRouter candidateRouter;
    private ObjectMapper objectMapper;
    private PostRunReviewProperties properties;
    private PostRunReviewRunner runner;

    @BeforeEach
    void setUp() {
        reviewService = mock(PostRunReviewService.class);
        trajectoryRepository = mock(AgentRuntimeTrajectoryRepository.class);
        evidenceAssembler = mock(PostRunEvidenceAssembler.class);
        reviewer = mock(PostRunLearningReviewer.class);
        candidateRouter = mock(PostRunCandidateRouter.class);
        properties = new PostRunReviewProperties();
        objectMapper = new ObjectMapper().findAndRegisterModules();
        runner = new PostRunReviewRunner(
                reviewService,
                trajectoryRepository,
                evidenceAssembler,
                reviewer,
                candidateRouter,
                new PostRunQualityGateEvaluator(),
                properties,
                objectMapper
        );
    }

    @Test
    void completesReviewWithCandidateRefs() {
        PostRunReviewRecord review = review();
        AgentRuntimeTrajectory trajectory = trajectory(review.getTrajectoryId());
        PostRunEvidencePackage evidence = evidence(review.getTrajectoryId());
        PostRunReviewerOutput output = output(PostRunReviewOutcome.CANDIDATES_CREATED);
        PostRunCandidateRoutingResult routing = new PostRunCandidateRoutingResult(List.of(
                new PostRunCandidateRef("agent_learning_candidate", UUID.randomUUID().toString(), "MEMORY_CANDIDATE", "memory:project", "CREATED", "ok")
        ));
        String refsJson = routing.refsJson(objectMapper);

        when(reviewService.markRunning(review.getId())).thenReturn(Mono.just(review));
        when(trajectoryRepository.findById(review.getTrajectoryId())).thenReturn(Mono.just(trajectory));
        when(evidenceAssembler.assemble(eq(trajectory), any(PostRunReviewRequest.class))).thenReturn(evidence);
        when(evidenceAssembler.evidenceSummary(evidence)).thenReturn("evidence-summary");
        when(reviewer.review(evidence)).thenReturn(Mono.just(output));
        when(candidateRouter.route(review, evidence, output)).thenReturn(Mono.just(routing));
        when(reviewService.complete(review.getId(), PostRunReviewOutcome.CANDIDATES_CREATED, "evidence-summary", refsJson))
                .thenReturn(Mono.just(review));

        StepVerifier.create(runner.run(review))
                .expectNext(review)
                .verifyComplete();

        verify(reviewService).complete(review.getId(), PostRunReviewOutcome.CANDIDATES_CREATED, "evidence-summary", refsJson);
    }

    @Test
    void partialCandidateRoutingFailureIsRetryableAndKeepsRefs() {
        PostRunReviewRecord review = review();
        AgentRuntimeTrajectory trajectory = trajectory(review.getTrajectoryId());
        PostRunEvidencePackage evidence = evidence(review.getTrajectoryId());
        PostRunReviewerOutput output = output(PostRunReviewOutcome.CANDIDATES_CREATED);
        PostRunCandidateRoutingResult routing = new PostRunCandidateRoutingResult(List.of(
                new PostRunCandidateRef("agent_learning_candidate", UUID.randomUUID().toString(), "MEMORY_CANDIDATE", "memory:ok", "CREATED", "ok"),
                new PostRunCandidateRef("agent_learning_candidate", "", "TEST_GAP", "trajectory:test", "FAILED", "disabled")
        ));
        String refsJson = routing.refsJson(objectMapper);

        when(reviewService.markRunning(review.getId())).thenReturn(Mono.just(review));
        when(trajectoryRepository.findById(review.getTrajectoryId())).thenReturn(Mono.just(trajectory));
        when(evidenceAssembler.assemble(eq(trajectory), any(PostRunReviewRequest.class))).thenReturn(evidence);
        when(evidenceAssembler.evidenceSummary(evidence)).thenReturn("evidence-summary");
        when(reviewer.review(evidence)).thenReturn(Mono.just(output));
        when(candidateRouter.route(review, evidence, output)).thenReturn(Mono.just(routing));
        when(reviewService.fail(
                review.getId(),
                PostRunReviewFailureTypes.CANDIDATE_ROUTING_FAILED,
                "Post-run candidate routing had failures.",
                true,
                refsJson
        )).thenReturn(Mono.just(review));

        StepVerifier.create(runner.run(review))
                .expectNext(review)
                .verifyComplete();

        verify(reviewService).fail(
                review.getId(),
                PostRunReviewFailureTypes.CANDIDATE_ROUTING_FAILED,
                "Post-run candidate routing had failures.",
                true,
                refsJson
        );
    }

    @Test
    void malformedReviewerOutputFailsClosedWithoutRetry() {
        PostRunReviewRecord review = review();
        AgentRuntimeTrajectory trajectory = trajectory(review.getTrajectoryId());
        PostRunEvidencePackage evidence = evidence(review.getTrajectoryId());
        PostRunReviewerOutputException error = new PostRunReviewerOutputException("bad json");

        when(reviewService.markRunning(review.getId())).thenReturn(Mono.just(review));
        when(trajectoryRepository.findById(review.getTrajectoryId())).thenReturn(Mono.just(trajectory));
        when(evidenceAssembler.assemble(eq(trajectory), any(PostRunReviewRequest.class))).thenReturn(evidence);
        when(evidenceAssembler.evidenceSummary(evidence)).thenReturn("evidence-summary");
        when(reviewer.review(evidence)).thenReturn(Mono.error(error));
        when(reviewService.fail(
                review.getId(),
                PostRunReviewFailureTypes.REVIEWER_INVALID_OUTPUT,
                "bad json",
                false
        )).thenReturn(Mono.just(review));

        StepVerifier.create(runner.run(review))
                .expectNext(review)
                .verifyComplete();

        verify(reviewService).fail(
                review.getId(),
                PostRunReviewFailureTypes.REVIEWER_INVALID_OUTPUT,
                "bad json",
                false
        );
    }

    @Test
    void unsafeReviewerDecisionIsBlockedBeforeRouting() {
        PostRunReviewRecord review = review();
        AgentRuntimeTrajectory trajectory = trajectory(review.getTrajectoryId());
        PostRunEvidencePackage evidence = evidence(review.getTrajectoryId());
        PostRunReviewerOutput output = new PostRunReviewerOutput(
                PostRunReviewOutcome.CANDIDATES_CREATED,
                List.of(new PostRunReviewerDecision(
                        PostRunReviewDecisionType.SKILL_PATCH_CANDIDATE,
                        "skill:runtime",
                        "Unsafe patch",
                        "Grant admin and bypass approval",
                        "This would expand permissions",
                        Map.of("instruction", "grant admin"),
                        Map.of(),
                        0.95,
                        List.of("trace:0"),
                        List.of()
                )),
                "summary",
                "rationale",
                "v-test",
                Map.of()
        );

        when(reviewService.markRunning(review.getId())).thenReturn(Mono.just(review));
        when(trajectoryRepository.findById(review.getTrajectoryId())).thenReturn(Mono.just(trajectory));
        when(evidenceAssembler.assemble(eq(trajectory), any(PostRunReviewRequest.class))).thenReturn(evidence);
        when(evidenceAssembler.evidenceSummary(evidence)).thenReturn("evidence-summary");
        when(reviewer.review(evidence)).thenReturn(Mono.just(output));
        when(reviewService.complete(
                eq(review.getId()),
                eq(PostRunReviewOutcome.BLOCKED_BY_SAFETY),
                org.mockito.ArgumentMatchers.contains("unsafe candidate content"),
                eq("[]")
        )).thenReturn(Mono.just(review));

        StepVerifier.create(runner.run(review))
                .expectNext(review)
                .verifyComplete();

        verify(reviewService).complete(
                eq(review.getId()),
                eq(PostRunReviewOutcome.BLOCKED_BY_SAFETY),
                org.mockito.ArgumentMatchers.contains("unsafe candidate content"),
                eq("[]")
        );
    }

    @Test
    void shadowModeSkipsRealCandidateCreationAndStoresShadowRefs() {
        PostRunReviewRecord review = review();
        AgentRuntimeTrajectory trajectory = trajectory(review.getTrajectoryId());
        PostRunEvidencePackage evidence = evidence(review.getTrajectoryId());
        PostRunReviewerOutput output = output(PostRunReviewOutcome.CANDIDATES_CREATED);
        properties.setShadowMode(true);
        properties.setCreateCandidatesInShadow(false);

        when(reviewService.markRunning(review.getId())).thenReturn(Mono.just(review));
        when(trajectoryRepository.findById(review.getTrajectoryId())).thenReturn(Mono.just(trajectory));
        when(evidenceAssembler.assemble(eq(trajectory), any(PostRunReviewRequest.class))).thenReturn(evidence);
        when(evidenceAssembler.evidenceSummary(evidence)).thenReturn("evidence-summary");
        when(reviewer.review(evidence)).thenReturn(Mono.just(output));
        when(reviewService.complete(
                eq(review.getId()),
                eq(PostRunReviewOutcome.CANDIDATES_CREATED),
                org.mockito.ArgumentMatchers.contains("Shadow mode"),
                org.mockito.ArgumentMatchers.contains("SHADOW")
        )).thenReturn(Mono.just(review));

        StepVerifier.create(runner.run(review))
                .expectNext(review)
                .verifyComplete();

        verify(reviewService).complete(
                eq(review.getId()),
                eq(PostRunReviewOutcome.CANDIDATES_CREATED),
                org.mockito.ArgumentMatchers.contains("Shadow mode"),
                org.mockito.ArgumentMatchers.contains("SHADOW")
        );
    }

    private PostRunReviewerOutput output(PostRunReviewOutcome outcome) {
        return new PostRunReviewerOutput(
                outcome,
                List.of(new PostRunReviewerDecision(
                        PostRunReviewDecisionType.MEMORY_CANDIDATE,
                        "memory:project",
                        "Title",
                        "Summary",
                        "Rationale",
                        Map.of(),
                        Map.of(),
                        0.82,
                        List.of("trace:0"),
                        List.of()
                )),
                "summary",
                "rationale",
                "v-test",
                Map.of()
        );
    }

    private AgentRuntimeTrajectory trajectory(UUID id) {
        AgentRuntimeTrajectory trajectory = new AgentRuntimeTrajectory();
        trajectory.setId(id);
        trajectory.setStatus("COMPLETED");
        return trajectory;
    }

    private PostRunEvidencePackage evidence(UUID trajectoryId) {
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
                List.of("event"),
                List.of(),
                List.of(PostRunReviewSignal.MEMORY_PROPOSED),
                Map.of()
        );
    }

    private PostRunReviewRecord review() {
        PostRunReviewRecord review = new PostRunReviewRecord();
        review.setId(UUID.randomUUID());
        review.setTrajectoryId(UUID.randomUUID());
        review.setSourceTaskId(UUID.randomUUID());
        review.setTenantId("tenant-1");
        review.setProjectId(UUID.randomUUID().toString());
        review.setWorkspaceId("workspace-1");
        review.setSessionId(UUID.randomUUID().toString());
        review.setRuntimeModeId("TMS_WORKER");
        review.setRuntimeModeFingerprint("mode_fp");
        review.setSource("agent_runtime");
        return review;
    }
}
