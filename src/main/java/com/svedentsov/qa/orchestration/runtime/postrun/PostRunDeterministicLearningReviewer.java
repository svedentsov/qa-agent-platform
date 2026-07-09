package com.svedentsov.qa.orchestration.runtime.postrun;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Описывает вложенный компонент Post Run Deterministic Learning Reviewer, используемый в контуре post-run анализа agent runtime.
 */
@Component
@ConditionalOnProperty(
        prefix = "app.agent-runtime.post-run-review",
        name = "ai-reviewer-enabled",
        havingValue = "false",
        matchIfMissing = true
)
public class PostRunDeterministicLearningReviewer implements PostRunLearningReviewer {

    private final PostRunReviewProperties properties;

    public PostRunDeterministicLearningReviewer(PostRunReviewProperties properties) {
        this.properties = properties == null ? new PostRunReviewProperties() : properties;
    }

    public PostRunDeterministicLearningReviewer() {
        this(new PostRunReviewProperties());
    }

    @Override
    public Mono<PostRunReviewerOutput> review(PostRunEvidencePackage evidence) {
        if (evidence == null || (!evidence.containsError() && evidence.signals().isEmpty())) {
            return Mono.just(noOp("No post-run learning signal was detected."));
        }
        List<PostRunReviewerDecision> decisions = new ArrayList<>();
        if (evidence.hasSignal(PostRunReviewSignal.MEMORY_PROPOSED)) {
            decisions.add(candidate(
                    PostRunReviewDecisionType.MEMORY_CANDIDATE,
                    "memory:post-run-review",
                    "Review memory proposal",
                    "A completed trajectory proposed a memory update; review it before promotion.",
                    evidence,
                    0.76
            ));
        }
        if (evidence.hasSignal(PostRunReviewSignal.SKILL_UPDATE_PROPOSED)) {
            decisions.add(candidate(
                    PostRunReviewDecisionType.SKILL_PATCH_CANDIDATE,
                    "skill:post-run-learning",
                    "Review skill update proposal",
                    "A completed trajectory proposed a reusable skill change; route it to skill review.",
                    evidence,
                    0.81
            ));
        }
        if (decisions.isEmpty() && (evidence.containsError() || evidence.hasSignal(PostRunReviewSignal.FAILED_TRAJECTORY)
                || evidence.hasSignal(PostRunReviewSignal.TOOL_FAILURE)
                || evidence.hasSignal(PostRunReviewSignal.DENIED_BY_MODE)
                || evidence.hasSignal(PostRunReviewSignal.TASK_BLOCKED))) {
            decisions.add(candidate(
                    PostRunReviewDecisionType.TEST_GAP,
                    "trajectory:" + evidence.trajectoryId(),
                    "Review failed trajectory pattern",
                    "The trajectory ended with a failure or blocking signal; add regression coverage or troubleshooting notes.",
                    evidence,
                    0.72
            ));
        }
        if (decisions.isEmpty()) {
            return Mono.just(noOp("Signals were informational only; no candidate was created."));
        }
        return Mono.just(new PostRunReviewerOutput(
                PostRunReviewOutcome.CANDIDATES_CREATED,
                decisions.stream().limit(maxCandidates()).toList(),
                "Deterministic post-run reviewer created evidence-backed candidates.",
                "Fallback reviewer uses sanitized signals only and never mutates memory or skills.",
                properties.getReviewerVersion(),
                Map.of("reviewer", "deterministic")
        ));
    }

    private PostRunReviewerOutput noOp(String summary) {
        return new PostRunReviewerOutput(
                PostRunReviewOutcome.NO_OP,
                List.of(),
                summary,
                "No safe evidence-backed learning candidate was found.",
                properties.getReviewerVersion(),
                Map.of("reviewer", "deterministic")
        );
    }

    private PostRunReviewerDecision candidate(
            PostRunReviewDecisionType type,
            String targetRef,
            String title,
            String summary,
            PostRunEvidencePackage evidence,
            double confidence
    ) {
        return new PostRunReviewerDecision(
                type,
                targetRef,
                title,
                summary,
                "Created from deterministic post-run signals and references only sanitized evidence.",
                Map.of(
                        "source", "post_run_review",
                        "trajectoryId", evidence.trajectoryId() == null ? "" : evidence.trajectoryId().toString(),
                        "signals", evidence.signals().stream().map(Enum::name).toList()
                ),
                Map.of(
                        "confidence", confidence,
                        "shadowMode", properties.isShadowMode(),
                        "autoPromote", false
                ),
                confidence,
                evidenceRefs(evidence),
                List.of("post-run", "deterministic")
        );
    }

    private List<String> evidenceRefs(PostRunEvidencePackage evidence) {
        if (evidence == null) {
            return List.of("summary:missing-evidence");
        }
        if (!evidence.traceEvents().isEmpty()) {
            return List.of("trace:0");
        }
        return List.of("summary:signals");
    }

    private int maxCandidates() {
        return Math.max(1, properties.getMaxCandidatesPerReview());
    }
}
