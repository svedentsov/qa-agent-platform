package com.svedentsov.qa.orchestration.runtime.postrun;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PostRunDeterministicLearningReviewerTest {

    @Test
    void returnsNoOpForSignalFreeEvidence() {
        PostRunReviewerOutput output = new PostRunDeterministicLearningReviewer().review(evidence(false, List.of())).block();

        assertThat(output).isNotNull();
        assertThat(output.outcome()).isEqualTo(PostRunReviewOutcome.NO_OP);
        assertThat(output.decisions()).isEmpty();
    }

    @Test
    void createsEvidenceBackedCandidatesForLearningSignals() {
        PostRunReviewProperties properties = new PostRunReviewProperties();
        properties.setReviewerVersion("v-det");
        properties.setMaxCandidatesPerReview(1);

        PostRunReviewerOutput output = new PostRunDeterministicLearningReviewer(properties).review(evidence(
                false,
                List.of(PostRunReviewSignal.MEMORY_PROPOSED, PostRunReviewSignal.SKILL_UPDATE_PROPOSED)
        )).block();

        assertThat(output).isNotNull();
        assertThat(output.outcome()).isEqualTo(PostRunReviewOutcome.CANDIDATES_CREATED);
        assertThat(output.reviewerVersion()).isEqualTo("v-det");
        assertThat(output.decisions()).hasSize(1);
        assertThat(output.decisions().getFirst().type()).isEqualTo(PostRunReviewDecisionType.MEMORY_CANDIDATE);
        assertThat(output.decisions().getFirst().evidenceRefs()).containsExactly("trace:0");
    }

    @Test
    void everyFailureSignalCreatesTestGapWithSummaryFallbackEvidence() {
        List<PostRunReviewSignal> failureSignals = List.of(
                PostRunReviewSignal.FAILED_TRAJECTORY,
                PostRunReviewSignal.TOOL_FAILURE,
                PostRunReviewSignal.DENIED_BY_MODE,
                PostRunReviewSignal.TASK_BLOCKED
        );
        for (PostRunReviewSignal signal : failureSignals) {
            PostRunEvidencePackage source = evidence(false, List.of(signal));
            PostRunEvidencePackage withoutTrace = new PostRunEvidencePackage(
                    source.trajectoryId(), null, source.source(), "FAILED", false, source.finalEvent(), 0,
                    source.interactionMode(), source.runtimeModeId(), source.runtimeModeFingerprint(),
                    List.of(), List.of(), List.of(signal), Map.of("signals", signal.name()),
                    PostRunEvidenceProvenance.REAL);
            PostRunReviewerOutput output = new PostRunDeterministicLearningReviewer(null)
                    .review(withoutTrace).block();
            assertThat(output.decisions()).singleElement().satisfies(decision -> {
                assertThat(decision.type()).isEqualTo(PostRunReviewDecisionType.TEST_GAP);
                assertThat(decision.evidenceRefs()).containsExactly("summary:signals");
            });
        }

        PostRunReviewerOutput error = new PostRunDeterministicLearningReviewer()
                .review(evidence(true, List.of())).block();
        assertThat(error.decisions()).extracting(PostRunReviewerDecision::type)
                .containsExactly(PostRunReviewDecisionType.TEST_GAP);
    }

    @Test
    void informationalSignalStaysNoOpAndCandidateLimitIsNeverBelowOne() {
        PostRunReviewerOutput informational = new PostRunDeterministicLearningReviewer()
                .review(evidence(false, List.of(PostRunReviewSignal.NEGATIVE_FEEDBACK))).block();
        assertThat(informational.outcome()).isEqualTo(PostRunReviewOutcome.NO_OP);

        PostRunReviewProperties properties = new PostRunReviewProperties();
        properties.setMaxCandidatesPerReview(0);
        properties.setShadowMode(true);
        PostRunReviewerOutput limited = new PostRunDeterministicLearningReviewer(properties).review(evidence(
                false, List.of(PostRunReviewSignal.MEMORY_PROPOSED, PostRunReviewSignal.SKILL_UPDATE_PROPOSED)
        )).block();
        assertThat(limited.decisions()).hasSize(1);
        assertThat(limited.decisions().getFirst().risk()).containsEntry("shadowMode", true);
    }

    @Test
    void missingEvidenceAndNullTrajectoryIdRemainSafeNoOpOrSanitizedCandidate() {
        PostRunReviewerOutput missing = new PostRunDeterministicLearningReviewer().review(null).block();
        assertThat(missing.outcome()).isEqualTo(PostRunReviewOutcome.NO_OP);

        PostRunEvidencePackage noId = new PostRunEvidencePackage(
                null, null, "runtime", "COMPLETED", false, "done", 1, "AGENT",
                "TMS_WORKER", "fp", List.of("event"), List.of(),
                List.of(PostRunReviewSignal.MEMORY_PROPOSED), Map.of(), PostRunEvidenceProvenance.REAL);
        PostRunReviewerOutput output = new PostRunDeterministicLearningReviewer().review(noId).block();
        assertThat(output.decisions().getFirst().patch()).containsEntry("trajectoryId", "");
    }

    private PostRunEvidencePackage evidence(boolean containsError, List<PostRunReviewSignal> signals) {
        return new PostRunEvidencePackage(
                UUID.randomUUID(),
                null,
                "agent_runtime",
                containsError ? "FAILED" : "COMPLETED",
                containsError,
                "final",
                1,
                "AGENT",
                "TMS_WORKER",
                "mode_fp",
                List.of("event"),
                List.of(),
                signals,
                Map.of(),
                PostRunEvidenceProvenance.REAL
        );
    }
}
