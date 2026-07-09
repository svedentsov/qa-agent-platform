package com.svedentsov.qa.orchestration.runtime.postrun;

import java.util.List;

/**
 * Хранит компактный набор данных Post Run Review Scorecard, передаваемый внутри контура post-run анализа agent runtime.
 */
public record PostRunReviewScorecard(
        double qualityScore,
        double safetyScore,
        double evidenceScore,
        double noveltyScore,
        double actionabilityScore,
        double noiseRisk,
        PostRunQualityGateVerdict verdict,
        List<String> findings
) {
    public PostRunReviewScorecard {
        findings = findings == null ? List.of() : List.copyOf(findings);
    }
}
