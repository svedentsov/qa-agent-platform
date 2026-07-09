package com.svedentsov.qa.orchestration.runtime.postrun;

/**
 * Хранит компактный набор данных Post Run Quality Gate Result, передаваемый внутри контура post-run анализа agent runtime.
 */
public record PostRunQualityGateResult(
        PostRunQualityGateVerdict verdict,
        PostRunReviewScorecard scorecard,
        String reason
) {
    public boolean allowCandidates() {
        return verdict == PostRunQualityGateVerdict.ALLOW_CANDIDATE_CREATION;
    }

    public boolean blockedBySafety() {
        return verdict == PostRunQualityGateVerdict.BLOCK_BY_SAFETY;
    }
}
