package com.svedentsov.qa.orchestration.runtime.postrun;

/**
 * Хранит компактный набор данных Post Run Quality Gate Result, передаваемый внутри контура post-run анализа agent runtime.
 */
public record PostRunQualityGateResult(
        PostRunQualityGateVerdict verdict,
        PostRunReviewScorecard scorecard,
        String reason
) {
    public static PostRunQualityGateResult notEvaluated(String reason, String finding) {
        return new PostRunQualityGateResult(
                PostRunQualityGateVerdict.NOT_EVALUATED,
                new PostRunReviewScorecard(
                        0.0, 1.0, 0.0, 0.0, 0.0, 1.0,
                        PostRunQualityGateVerdict.NOT_EVALUATED,
                        java.util.List.of(finding == null || finding.isBlank()
                                ? "evidence_not_evaluated"
                                : finding)
                ),
                reason == null || reason.isBlank() ? "evidence was not evaluated" : reason
        );
    }

    public boolean allowCandidates() {
        return verdict == PostRunQualityGateVerdict.ALLOW_CANDIDATE_CREATION;
    }

    public boolean blockedBySafety() {
        return verdict == PostRunQualityGateVerdict.BLOCK_BY_SAFETY;
    }

    public boolean notEvaluated() {
        return verdict == PostRunQualityGateVerdict.NOT_EVALUATED;
    }
}
