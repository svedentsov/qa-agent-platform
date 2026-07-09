package com.svedentsov.qa.orchestration.runtime.postrun;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PostRunDeterministicPrefilterTest {

    private PostRunReviewProperties properties;
    private PostRunDeterministicPrefilter prefilter;

    @BeforeEach
    void setUp() {
        properties = new PostRunReviewProperties();
        properties.setEnabled(true);
        prefilter = new PostRunDeterministicPrefilter(properties);
    }

    @Test
    void requiresReviewForFailedTrajectory() {
        PostRunPrefilterResult result = prefilter.evaluate(evidence(
                "FAILED",
                true,
                "TMS_WORKER",
                List.of(PostRunReviewSignal.FAILED_TRAJECTORY)
        ));

        assertThat(result.reviewRequired()).isTrue();
        assertThat(result.reason()).isEqualTo("failed_or_error_trajectory");
    }

    @Test
    void returnsNoOpForBoringSuccessfulTrajectory() {
        PostRunPrefilterResult result = prefilter.evaluate(evidence(
                "COMPLETED",
                false,
                "TMS_WORKER",
                List.of()
        ));

        assertThat(result.reviewRequired()).isFalse();
        assertThat(result.terminalOutcome()).isEqualTo(PostRunReviewOutcome.NO_OP);
        assertThat(result.reason()).isEqualTo("boring_success_no_signal");
    }

    @Test
    void skipsReviewerRuntimeModeToPreventSelfLoop() {
        PostRunPrefilterResult result = prefilter.evaluate(evidence(
                "COMPLETED",
                false,
                "POST_RUN_REVIEWER",
                List.of(PostRunReviewSignal.SKILL_UPDATE_PROPOSED)
        ));

        assertThat(result.reviewRequired()).isFalse();
        assertThat(result.terminalOutcome()).isEqualTo(PostRunReviewOutcome.SKIPPED_BY_POLICY);
        assertThat(result.reason()).isEqualTo("reviewer_runtime_mode_skipped");
    }

    @Test
    void skipsWhenFeatureFlagIsDisabled() {
        properties.setEnabled(false);

        PostRunPrefilterResult result = prefilter.evaluate(evidence(
                "COMPLETED",
                false,
                "TMS_WORKER",
                List.of()
        ));

        assertThat(result.reviewRequired()).isFalse();
        assertThat(result.terminalOutcome()).isEqualTo(PostRunReviewOutcome.SKIPPED_BY_POLICY);
        assertThat(result.reason()).isEqualTo("post_run_review_disabled");
    }

    private PostRunEvidencePackage evidence(
            String status,
            boolean containsError,
            String runtimeModeId,
            List<PostRunReviewSignal> signals
    ) {
        return new PostRunEvidencePackage(
                UUID.randomUUID(),
                null,
                "agent_runtime",
                status,
                containsError,
                "final",
                3,
                "AGENT",
                runtimeModeId,
                "mode_fp",
                List.of("agent_runtime_final_answer"),
                List.of(),
                signals,
                Map.of()
        );
    }
}
