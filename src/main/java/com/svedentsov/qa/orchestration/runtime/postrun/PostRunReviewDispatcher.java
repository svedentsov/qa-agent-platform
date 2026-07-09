package com.svedentsov.qa.orchestration.runtime.postrun;

import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

/**
 * Описывает вложенный компонент Post Run Review Dispatcher, используемый в контуре post-run анализа agent runtime.
 */
@Service
@RequiredArgsConstructor
public class PostRunReviewDispatcher {

    private final PostRunReviewService reviewService;
    private final AgentRuntimeTrajectoryRepository trajectoryRepository;
    private final PostRunEvidenceAssembler evidenceAssembler;
    private final PostRunDeterministicPrefilter prefilter;
    private final PostRunReviewBackpressureGuard backpressureGuard;

    public Mono<PostRunReviewRecord> dispatch(PostRunReviewRequest request) {
        return backpressureGuard.check()
                .then(reviewService.queue(request))
                .flatMap(review -> trajectoryRepository.findById(request.trajectoryId())
                        .switchIfEmpty(Mono.defer(() -> reviewService.fail(
                                review.getId(),
                                PostRunReviewFailureTypes.TRAJECTORY_NOT_FOUND,
                                "Trajectory not found: " + request.trajectoryId(),
                                false
                        ).then(Mono.empty())))
                        .flatMap(trajectory -> {
                            PostRunEvidencePackage evidence = evidenceAssembler.assemble(trajectory, request);
                            String summary = evidenceAssembler.evidenceSummary(evidence);
                            PostRunPrefilterResult result = prefilter.evaluate(evidence);
                            if (result.reviewRequired()) {
                                return reviewService.attachEvidence(review.getId(), summary);
                            }
                            if (result.terminalOutcome() == PostRunReviewOutcome.NO_OP) {
                                return reviewService.complete(review.getId(), PostRunReviewOutcome.NO_OP, summary, "[]");
                            }
                            return reviewService.skip(review.getId(), result.reason());
                        })
                        .onErrorResume(error -> reviewService.fail(
                                review.getId(),
                                PostRunReviewFailureTypes.EVIDENCE_ASSEMBLY_FAILED,
                                error.getMessage(),
                                true
                        )));
    }
}
