package com.svedentsov.qa.orchestration.runtime.postrun;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeoutException;

/**
 * Описывает вложенный компонент Post Run Review Runner, используемый в контуре post-run анализа agent runtime.
 */
@Service
@RequiredArgsConstructor
public class PostRunReviewRunner {

    private final PostRunReviewService reviewService;
    private final AgentRuntimeTrajectoryRepository trajectoryRepository;
    private final PostRunEvidenceAssembler evidenceAssembler;
    private final PostRunLearningReviewer reviewer;
    private final PostRunCandidateRouter candidateRouter;
    private final PostRunQualityGateEvaluator qualityGateEvaluator;
    private final PostRunReviewProperties properties;
    private final ObjectMapper objectMapper;

    public Mono<PostRunReviewRecord> run(UUID reviewId) {
        return reviewService.markRunning(reviewId).flatMap(this::runMarkedReview);
    }

    public Mono<PostRunReviewRecord> run(PostRunReviewRecord review) {
        if (review == null || review.getId() == null) {
            return Mono.error(new IllegalArgumentException("Post-run review is required"));
        }
        return reviewService.markRunning(review.getId()).flatMap(this::runMarkedReview);
    }

    private Mono<PostRunReviewRecord> runMarkedReview(PostRunReviewRecord review) {
        PostRunReviewRequest request = request(review);
        return trajectoryRepository.findById(review.getTrajectoryId())
                .switchIfEmpty(Mono.defer(() -> reviewService.fail(
                        review.getId(),
                        PostRunReviewFailureTypes.TRAJECTORY_NOT_FOUND,
                        "Trajectory not found: " + review.getTrajectoryId(),
                        false
                ).then(Mono.empty())))
                .flatMap(trajectory -> {
                    PostRunEvidencePackage evidence = evidenceAssembler.assemble(trajectory, request);
                    String evidenceSummary = evidenceAssembler.evidenceSummary(evidence);
                    return reviewer.review(evidence)
                            .timeout(properties.getReviewerTimeout())
                            .flatMap(output -> complete(review, evidence, evidenceSummary, output));
                })
                .onErrorResume(PostRunReviewerOutputException.class, error -> reviewService.fail(
                        review.getId(),
                        error.failureType(),
                        error.getMessage(),
                        false
                ))
                .onErrorResume(TimeoutException.class, error -> reviewService.fail(
                        review.getId(),
                        PostRunReviewFailureTypes.REVIEWER_TIMEOUT,
                        error.getMessage(),
                        true
                ))
                .onErrorResume(error -> reviewService.fail(
                        review.getId(),
                        PostRunReviewFailureTypes.REVIEWER_UNAVAILABLE,
                        error.getMessage(),
                        true
                ));
    }

    private Mono<PostRunReviewRecord> complete(
            PostRunReviewRecord review,
            PostRunEvidencePackage evidence,
            String evidenceSummary,
            PostRunReviewerOutput output
    ) {
        if (output == null) {
            return reviewService.fail(
                    review.getId(),
                    PostRunReviewFailureTypes.REVIEWER_INVALID_OUTPUT,
                    "Reviewer returned empty output.",
                    false
            );
        }
        if (output.outcome() == PostRunReviewOutcome.FAILED) {
            return reviewService.fail(
                    review.getId(),
                    PostRunReviewFailureTypes.REVIEWER_INVALID_OUTPUT,
                    output.rationale(),
                    false
            );
        }
        if (output.outcome() != PostRunReviewOutcome.CANDIDATES_CREATED) {
            return reviewService.complete(review.getId(), output.outcome(), evidenceSummary, "[]");
        }
        PostRunQualityGateResult gateResult = qualityGateEvaluator.evaluate(output, evidence);
        if (gateResult.blockedBySafety()) {
            return reviewService.complete(
                    review.getId(),
                    PostRunReviewOutcome.BLOCKED_BY_SAFETY,
                    evidenceSummary + "\nQuality gate: " + gateResult.reason(),
                    "[]"
            );
        }
        if (!gateResult.allowCandidates()) {
            return reviewService.complete(
                    review.getId(),
                    PostRunReviewOutcome.NO_OP,
                    evidenceSummary + "\nQuality gate: " + gateResult.reason(),
                    "[]"
            );
        }
        if (properties.isShadowMode() && !properties.isCreateCandidatesInShadow()) {
            return reviewService.complete(
                    review.getId(),
                    PostRunReviewOutcome.CANDIDATES_CREATED,
                    evidenceSummary + "\nShadow mode: candidate creation skipped after quality gate.",
                    shadowRefsJson(output)
            );
        }
        return candidateRouter.route(review, evidence, output)
                .flatMap(result -> {
                    String refsJson = result.refsJson(objectMapper);
                    if (result.hasFailures()) {
                        return reviewService.fail(
                                review.getId(),
                                PostRunReviewFailureTypes.CANDIDATE_ROUTING_FAILED,
                                "Post-run candidate routing had failures.",
                                true,
                                refsJson
                        );
                    }
                    return reviewService.complete(
                            review.getId(),
                            PostRunReviewOutcome.CANDIDATES_CREATED,
                            evidenceSummary,
                            refsJson
                    );
                });
    }

    private String shadowRefsJson(PostRunReviewerOutput output) {
        List<PostRunCandidateRef> refs = output.decisions().stream()
                .map(decision -> new PostRunCandidateRef(
                        "agent_learning_candidate",
                        "",
                        decision.type().name(),
                        decision.targetRef(),
                        "SHADOW",
                        "Shadow mode: candidate creation skipped"
                ))
                .toList();
        return new PostRunCandidateRoutingResult(refs).refsJson(objectMapper);
    }

    private PostRunReviewRequest request(PostRunReviewRecord review) {
        return new PostRunReviewRequest(
                review.getTrajectoryId(),
                review.getSourceTaskId(),
                review.getTenantId(),
                review.getProjectId(),
                review.getWorkspaceId(),
                review.getSessionId(),
                review.getRuntimeModeId(),
                review.getRuntimeModeFingerprint(),
                review.getSource(),
                false
        );
    }
}
