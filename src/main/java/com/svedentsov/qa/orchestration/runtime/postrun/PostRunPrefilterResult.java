package com.svedentsov.qa.orchestration.runtime.postrun;

/**
 * Хранит компактный набор данных Post Run Prefilter Result, передаваемый внутри контура post-run анализа agent runtime.
 */
public record PostRunPrefilterResult(
        boolean reviewRequired,
        PostRunReviewOutcome terminalOutcome,
        String reason
) {
    public static PostRunPrefilterResult reviewRequired(String reason) {
        return new PostRunPrefilterResult(true, null, reason);
    }

    public static PostRunPrefilterResult noOp(String reason) {
        return new PostRunPrefilterResult(false, PostRunReviewOutcome.NO_OP, reason);
    }

    public static PostRunPrefilterResult skipped(String reason) {
        return new PostRunPrefilterResult(false, PostRunReviewOutcome.SKIPPED_BY_POLICY, reason);
    }
}
