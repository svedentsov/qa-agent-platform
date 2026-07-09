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
                Map.of()
        );
    }
}
