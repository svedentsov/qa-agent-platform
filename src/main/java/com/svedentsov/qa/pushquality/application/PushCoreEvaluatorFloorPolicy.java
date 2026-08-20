package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
    .EvaluatorResultEnvelope;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
    .EvaluatorResultStatus;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

/**
 * Prevents a material failure in one calibrated core evaluator from being
 * hidden by the weighted mean of many unrelated successful checks.
 *
 * <p>The policy is deliberately limited to owners whose score directly
 * describes the quality of the visible push text. Advisory, contextual and
 * insight evaluators remain formula-only and therefore cannot unexpectedly
 * turn an otherwise acceptable row into a review.</p>
 */
final class PushCoreEvaluatorFloorPolicy {

    static final String VERSION = "push-core-evaluator-floor-v3";
    static final BigDecimal REVIEW_FLOOR = new BigDecimal("0.75");

    private static final Set<String> CORE_EVALUATORS = Set.of(
        "TOV_MESSAGE_SPECIFICITY",
        "TOV_PART_COHERENCE",
        "TOV_PART_INDEPENDENCE",
        "TOV_METAPHOR_NATURALNESS",
        "TOV_SEMANTIC_REDUNDANCY",
        "TOV_PRAGMATIC_APPROPRIATENESS",
        "TOV_RUSSIAN_ORTHOGRAPHY",
        "TOV_RUSSIAN_SYNTAX",
        "TOV_RUSSIAN_GOVERNMENT",
        "TOV_RUSSIAN_AGREEMENT",
        "TOV_RUSSIAN_COLLOCATION"
    );

    private PushCoreEvaluatorFloorPolicy() {
    }

    static boolean requiresReview(List<EvaluatorResultEnvelope> results) {
        return results.stream().anyMatch(
            PushCoreEvaluatorFloorPolicy::belowReviewFloor
        );
    }

    private static boolean belowReviewFloor(EvaluatorResultEnvelope result) {
        return result.applicable()
            && result.status() == EvaluatorResultStatus.COMPLETED
            && CORE_EVALUATORS.contains(result.evaluatorCode())
            && result.rawScore() != null
            && result.rawScore().compareTo(REVIEW_FLOOR) < 0;
    }
}
