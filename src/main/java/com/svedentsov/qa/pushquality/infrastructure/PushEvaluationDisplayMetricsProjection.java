package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.Verdict;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts.PersistedRowEvaluation;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.SemanticCompletion;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Builds the canonical display-metrics projection for every persistence path.
 */
final class PushEvaluationDisplayMetricsProjection {

    private PushEvaluationDisplayMetricsProjection() {
    }

    static Map<String, Object> project(
        PersistedRowEvaluation evaluation,
        SemanticCompletion semantic
    ) {
        Map<String, Object> display = new LinkedHashMap<>();
        var measurements = evaluation.contentMeasurements();
        if (measurements.available()) {
            display.put("titleCodePoints", measurements.titleCodePoints());
            display.put("titleGraphemes", measurements.titleGraphemes());
            display.put("titleUtf8Bytes", measurements.titleUtf8Bytes());
            display.put(
                "descriptionCodePoints",
                measurements.descriptionCodePoints()
            );
            display.put(
                "descriptionGraphemes",
                measurements.descriptionGraphemes()
            );
            display.put(
                "descriptionUtf8Bytes",
                measurements.descriptionUtf8Bytes()
            );
            display.put("payloadUtf8Bytes", measurements.payloadUtf8Bytes());
            display.put("truncated", false);
        }
        display.put(
            "scoreDefinitionVersion",
            evaluation.decision().softScore().definitionVersion()
        );
        display.put(
            "thresholdVersion",
            evaluation.decision().thresholdVersion()
        );
        display.put(
            "hardGatePolicyVersion",
            evaluation.decision().hardGatePolicyVersion()
        );
        if (evaluation.decision().decisionPolicyOutcome() != null) {
            display.put(
                "decisionPolicyOutcome",
                evaluation.decision().decisionPolicyOutcome()
            );
        }
        display.put(
            "dimensions",
            evaluation.decision().softScore().dimensions()
        );
        addProfileMetrics(display, semantic);
        display.put(
            "deterministicHardGateCount",
            evaluation.decision().deterministicHardGateCount()
        );
        display.put(
            "exactContentGroupFingerprint",
            evaluation.duplicateSignal().exactContentGroupFingerprint()
        );
        display.put(
            "exactContentGroupSize",
            evaluation.duplicateSignal().exactContentGroupSize()
        );
        display.put(
            "recipientGroupFingerprint",
            evaluation.duplicateSignal().recipientGroupFingerprint()
        );
        display.put(
            "recipientGroupSize",
            evaluation.duplicateSignal().recipientGroupSize()
        );
        return display;
    }

    static String effectiveVerdict(
        PersistedRowEvaluation evaluation,
        SemanticCompletion semantic
    ) {
        Verdict verdict = evaluation.decision().verdict();
        return semantic.reviewRequired() && verdict == Verdict.PASS
            ? Verdict.REVIEW.name()
            : verdict.name();
    }

    private static void addProfileMetrics(
        Map<String, Object> display,
        SemanticCompletion semantic
    ) {
        if (semantic == null) {
            return;
        }
        if (!semantic.evaluatorResults().isEmpty()) {
            display.put("evaluatorResults", semantic.evaluatorResults());
        }
        if (semantic.scoreSnapshot() != null) {
            display.put("scoreFormulaResult", semantic.scoreSnapshot());
        }
    }
}
