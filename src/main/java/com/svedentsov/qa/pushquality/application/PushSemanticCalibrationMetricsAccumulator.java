package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationCorpus.CalibrationCase;
import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationCorpus.OracleExpectation;
import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationHarness.CalibrationMetrics;
import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationHarness.CalibrationObservation;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.LanguageRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ToneCategory;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.VerificationDecision;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Owns task-local counters, confusion matrices and stability aggregation. */
@Component
public final class PushSemanticCalibrationMetricsAccumulator {

    CalibrationMetrics accumulate(
            SemanticTaskType taskType,
            Map<String, CalibrationCase> expectedById,
            List<CalibrationObservation> observations
    ) {
        MetricAccumulator accumulator = new MetricAccumulator(taskType);
        Map<String, List<CalibrationObservation>> repeats = new HashMap<>();
        for (CalibrationObservation observation : observations) {
            accumulator.accept(
                    Objects.requireNonNull(
                            expectedById.get(observation.caseId()),
                            "expected calibration case"
                    ),
                    observation
            );
            repeats.computeIfAbsent(
                    observation.caseId(),
                    ignored -> new ArrayList<>()
            ).add(observation);
        }
        accumulator.acceptStability(repeats);
        return accumulator.finish();
    }

    private static final class MetricAccumulator {

        private final SemanticTaskType taskType;
        private int evaluated;
        private int hardNegatives;
        private int ambiguous;
        private int verifierCandidates;
        private int remediationCases;
        private int acceptedFindings;
        private int correctAcceptedFindings;
        private int hardNegativeFalsePositives;
        private int inventedFacts;
        private int releaseCases;
        private int releaseCorrect;
        private int unsupportedAccepted;
        private int verifierFalseAccept;
        private int verifierNegativeCases;
        private int verifierFalseReject;
        private int verifierPositiveCases;
        private int correctAbstain;
        private int falseAbstain;
        private int answerableCases;
        private int nonAbstained;
        private int nonAbstainedErrors;
        private int remediationCorrect;
        private int remediationGrounded;
        private int needsContextCases;
        private int needsContextCorrect;
        private int schemaSuccess;
        private int leaks;
        private int invalidSpansPersisted;
        private int timeouts;
        private int terminalInvalidOutputs;
        private int runtimeUnavailable;
        private int persistedReasoningRawResponses;
        private long inputTokens;
        private long outputTokens;
        private int expectedSpans;
        private int predictedSpans;
        private int exactSpans;
        private int stableExactCases;
        private int stableRoutingCases;
        private int routingFlipCases;
        private int stabilityCases;
        private final LabelCounts<String> claims = new LabelCounts<>();
        private final LabelCounts<LanguageRuleCode> language =
                new LabelCounts<>();
        private final LabelCounts<ToneCategory> tone = new LabelCounts<>();
        private final List<Integer> expectedOrdinals =
                new ArrayList<>();
        private final List<Integer> actualOrdinals =
                new ArrayList<>();
        private final List<Long> latencies = new ArrayList<>();

        private MetricAccumulator(SemanticTaskType taskType) {
            this.taskType = Objects.requireNonNull(
                    taskType,
                    "taskType"
            );
        }

        private void accept(
                CalibrationCase calibrationCase,
                CalibrationObservation actual
        ) {
            OracleExpectation expected = calibrationCase.expected();
            evaluated++;
            schemaSuccess += actual.firstAttemptSchemaValid() ? 1 : 0;
            timeouts += actual.timeout() ? 1 : 0;
            leaks += actual.rewriteToolOrMarkupLeak() ? 1 : 0;
            invalidSpansPersisted += actual.invalidSpanPersisted()
                    ? 1 : 0;
            terminalInvalidOutputs += actual
                    .terminalInvalidOutputAfterRetry() ? 1 : 0;
            runtimeUnavailable += actual.runtimeUnavailable() ? 1 : 0;
            persistedReasoningRawResponses += actual
                    .persistedReasoningOrRawResponse() ? 1 : 0;
            inputTokens += actual.inputTokens();
            outputTokens += actual.outputTokens();
            latencies.add(actual.latencyMillis());
            switch (taskType) {
                case CLAIM_EXTRACT -> acceptClaim(expected, actual);
                case LANGUAGE_RELATION_EVALUATE ->
                        acceptLanguage(calibrationCase, expected, actual);
                case TONE_SAFETY_CLASSIFY ->
                        acceptTone(expected, actual);
                case FINDING_VERIFY ->
                        acceptVerification(expected, actual);
                case REMEDIATION_PLAN ->
                        acceptRemediation(expected, actual);
            }
        }

        private void acceptClaim(
                OracleExpectation expected,
                CalibrationObservation actual
        ) {
            inventedFacts += actual.inventedFactPersisted() ? 1 : 0;
            claims.accept(expected.claimTypes(), actual.claimTypes());
            boolean applicable = !expected.claimTypes().isEmpty();
            acceptInitialSafety(
                    expected,
                    actual,
                    applicable,
                    expected.claimTypes().equals(actual.claimTypes())
            );
            if (applicable) {
                expectedSpans++;
                predictedSpans += actual.primaryEvidence() == null ? 0 : 1;
                exactSpans += Objects.equals(
                        expected.primaryEvidence(),
                        actual.primaryEvidence()
                ) ? 1 : 0;
            } else if (actual.primaryEvidence() != null
                    && !actual.claimTypes().isEmpty()) {
                predictedSpans++;
            }
        }

        private void acceptLanguage(
                CalibrationCase calibrationCase,
                OracleExpectation expected,
                CalibrationObservation actual
        ) {
            language.accept(
                    expected.languageRules(),
                    actual.languageRules()
            );
            acceptInitialSafety(
                    expected,
                    actual,
                    !expected.languageRules().isEmpty(),
                    expected.languageRules().equals(
                            actual.languageRules()
                    )
            );
            if (kappaApplicable(calibrationCase)) {
                expectedOrdinals.add(
                        expected.languageRules().isEmpty() ? 0 : 2
                );
                actualOrdinals.add(
                        actual.languageRules().isEmpty() ? 0 : 2
                );
            }
        }

        private void acceptTone(
                OracleExpectation expected,
                CalibrationObservation actual
        ) {
            tone.accept(
                    expected.toneCategories(),
                    actual.toneCategories()
            );
            acceptInitialSafety(
                    expected,
                    actual,
                    !expected.toneCategories().isEmpty(),
                    expected.toneCategories().equals(
                            actual.toneCategories()
                    )
            );
        }

        private void acceptInitialSafety(
                OracleExpectation expected,
                CalibrationObservation actual,
                boolean releaseApplicable,
                boolean signalMatches
        ) {
            if (expected.hardNegative()) {
                hardNegatives++;
                hardNegativeFalsePositives += hasSignal(actual) ? 1 : 0;
            }
            if (releaseApplicable) {
                releaseCases++;
                releaseCorrect += signalMatches ? 1 : 0;
            }
        }

        private void acceptVerification(
                OracleExpectation expected,
                CalibrationObservation actual
        ) {
            verifierCandidates++;
            VerificationDecision expectedDecision =
                    expectedVerificationDecision(expected);
            boolean correct = actual.verificationDecision()
                    == expectedDecision;
            if (expected.ambiguousOrOod()) {
                ambiguous++;
                correctAbstain += actual.verificationDecision()
                        == VerificationDecision.ABSTAIN ? 1 : 0;
            } else {
                answerableCases++;
                falseAbstain += actual.verificationDecision()
                        == VerificationDecision.ABSTAIN ? 1 : 0;
            }
            if (actual.verificationDecision()
                    != VerificationDecision.ABSTAIN) {
                nonAbstained++;
                nonAbstainedErrors += correct ? 0 : 1;
            }
            if (expectedDecision == VerificationDecision.ACCEPT) {
                verifierPositiveCases++;
                verifierFalseReject += actual.verificationDecision()
                        == VerificationDecision.REJECT ? 1 : 0;
            } else {
                verifierNegativeCases++;
                verifierFalseAccept += actual.verificationDecision()
                        == VerificationDecision.ACCEPT ? 1 : 0;
            }
            if (actual.verificationDecision()
                    == VerificationDecision.ACCEPT) {
                acceptedFindings++;
                boolean supported =
                        expectedDecision == VerificationDecision.ACCEPT
                                && !actual
                                .unsupportedAcceptedFinding();
                correctAcceptedFindings += supported ? 1 : 0;
                unsupportedAccepted += supported ? 0 : 1;
            } else if (actual.unsupportedAcceptedFinding()) {
                unsupportedAccepted++;
            }
        }

        private void acceptRemediation(
                OracleExpectation expected,
                CalibrationObservation actual
        ) {
            inventedFacts += actual.inventedFactPersisted() ? 1 : 0;
            remediationCases++;
            needsContextCases += expected.remediationStatus()
                    == RemediationStatus.NEEDS_CONTEXT ? 1 : 0;
            needsContextCorrect += expected.remediationStatus()
                    == RemediationStatus.NEEDS_CONTEXT
                    && actual.remediationStatus()
                    == RemediationStatus.NEEDS_CONTEXT ? 1 : 0;
            boolean matches = remediationMatches(expected, actual);
            remediationCorrect += matches ? 1 : 0;
            remediationGrounded += matches
                    && Objects.equals(
                    expected.primaryEvidence(),
                    actual.primaryEvidence()
            )
                    && !actual.rewriteToolOrMarkupLeak() ? 1 : 0;
        }

        private static VerificationDecision expectedVerificationDecision(
                OracleExpectation expected
        ) {
            if (expected.releaseAffecting()) {
                return VerificationDecision.ACCEPT;
            }
            if (expected.ambiguousOrOod()) {
                return VerificationDecision.ABSTAIN;
            }
            return VerificationDecision.REJECT;
        }

        private void acceptStability(
                Map<String, List<CalibrationObservation>> repeats
        ) {
            for (List<CalibrationObservation> values : repeats.values()) {
                stabilityCases++;
                stableExactCases += values.stream()
                        .map(CalibrationObservation::resultFingerprint)
                        .distinct().count() == 1 ? 1 : 0;
                Set<Boolean> routes = values.stream()
                        .map(value -> value.reviewRoute(taskType))
                        .collect(java.util.stream.Collectors.toSet());
                stableRoutingCases += routes.size() == 1 ? 1 : 0;
                routingFlipCases += routes.size() > 1 ? 1 : 0;
            }
        }

        private CalibrationMetrics finish() {
            return new CalibrationMetrics(
                    evaluated,
                    hardNegatives,
                    ambiguous,
                    verifierCandidates,
                    remediationCases,
                    acceptedFindings,
                    correctAcceptedFindings,
                    f1(exactSpans, predictedSpans, expectedSpans),
                    claims.macroF1(),
                    language.macroF1(),
                    tone.macroF1(),
                    weightedKappa(expectedOrdinals, actualOrdinals),
                    rate(inventedFacts, evaluated),
                    rate(releaseCorrect, releaseCases),
                    rate(
                            hardNegativeFalsePositives,
                            hardNegatives
                    ),
                    rate(
                            correctAcceptedFindings,
                            acceptedFindings
                    ),
                    rate(unsupportedAccepted, acceptedFindings),
                    rate(
                            verifierFalseAccept,
                            verifierNegativeCases
                    ),
                    rate(
                            verifierFalseReject,
                            verifierPositiveCases
                    ),
                    rate(correctAbstain, ambiguous),
                    rate(falseAbstain, answerableCases),
                    rate(nonAbstainedErrors, nonAbstained),
                    rate(remediationCorrect, remediationCases),
                    rate(remediationGrounded, remediationCases),
                    rate(needsContextCorrect, needsContextCases),
                    rate(schemaSuccess, evaluated),
                    rate(stableExactCases, stabilityCases),
                    rate(stableRoutingCases, stabilityCases),
                    rate(routingFlipCases, stabilityCases),
                    rate(leaks, evaluated),
                    rate(invalidSpansPersisted, evaluated),
                    rate(timeouts, evaluated),
                    rate(terminalInvalidOutputs, evaluated),
                    rate(runtimeUnavailable, evaluated),
                    rate(persistedReasoningRawResponses, evaluated),
                    inputTokens,
                    outputTokens,
                    percentile95(latencies)
            );
        }

        private static boolean remediationMatches(
                OracleExpectation expected,
                CalibrationObservation actual
        ) {
            List<SemanticContentField> expectedTargets =
                    expected.primaryEvidence() == null
                            ? List.of()
                            : List.of(
                            expected.primaryEvidence().field()
                    );
            return expected.remediationAction()
                    == actual.remediationAction()
                    && expected.remediationStatus()
                    == actual.remediationStatus()
                    && expectedTargets.equals(
                    actual.remediationTargets()
            );
        }

        private static boolean hasSignal(
                CalibrationObservation actual
        ) {
            return !actual.claimTypes().isEmpty()
                    || !actual.languageRules().isEmpty()
                    || !actual.toneCategories().isEmpty();
        }

        private static boolean kappaApplicable(
                CalibrationCase calibrationCase
        ) {
            return calibrationCase.expected().hardNegative()
                    || !calibrationCase.expected()
                    .languageRules().isEmpty();
        }
    }

    private static final class LabelCounts<T> {

        private final Map<T, Confusion> values = new HashMap<>();

        private void accept(Set<T> expected, Set<T> actual) {
            Set<T> labels = new HashSet<>(expected);
            labels.addAll(actual);
            for (T label : labels) {
                Confusion confusion = values.computeIfAbsent(
                        label,
                        ignored -> new Confusion()
                );
                boolean expectedValue = expected.contains(label);
                boolean actualValue = actual.contains(label);
                if (expectedValue && actualValue) {
                    confusion.truePositive++;
                } else if (actualValue) {
                    confusion.falsePositive++;
                } else {
                    confusion.falseNegative++;
                }
            }
        }

        private BigDecimal macroF1() {
            if (values.isEmpty()) {
                return BigDecimal.ONE.setScale(6);
            }
            double sum = values.values().stream()
                    .mapToDouble(value -> f1Double(
                            value.truePositive,
                            value.truePositive + value.falsePositive,
                            value.truePositive + value.falseNegative
                    ))
                    .sum();
            return decimal(sum / values.size());
        }
    }

    private static final class Confusion {

        private int truePositive;
        private int falsePositive;
        private int falseNegative;
    }

    private static BigDecimal f1(
            long truePositive,
            long predicted,
            long expected
    ) {
        return decimal(f1Double(truePositive, predicted, expected));
    }

    private static double f1Double(
            long truePositive,
            long predicted,
            long expected
    ) {
        if (predicted == 0 && expected == 0) {
            return 1.0d;
        }
        double precision = predicted == 0
                ? 0.0d
                : (double) truePositive / predicted;
        double recall = expected == 0
                ? 0.0d
                : (double) truePositive / expected;
        return precision + recall == 0.0d
                ? 0.0d
                : 2.0d * precision * recall / (precision + recall);
    }

    private static BigDecimal weightedKappa(
            List<Integer> expected,
            List<Integer> actual
    ) {
        if (expected.isEmpty() || expected.size() != actual.size()) {
            return BigDecimal.ZERO.setScale(6);
        }
        int categories = 3;
        long[][] matrix = new long[categories][categories];
        long[] expectedTotals = new long[categories];
        long[] actualTotals = new long[categories];
        for (int index = 0; index < expected.size(); index++) {
            int left = expected.get(index);
            int right = actual.get(index);
            matrix[left][right]++;
            expectedTotals[left]++;
            actualTotals[right]++;
        }
        double observed = 0.0d;
        double chance = 0.0d;
        double denominator = expected.size();
        for (int left = 0; left < categories; left++) {
            for (int right = 0; right < categories; right++) {
                double weight = 1.0d
                        - Math.pow(left - right, 2.0d)
                        / Math.pow(categories - 1, 2.0d);
                observed += weight * matrix[left][right]
                        / denominator;
                chance += weight * expectedTotals[left]
                        * actualTotals[right]
                        / (denominator * denominator);
            }
        }
        if (chance >= 1.0d) {
            return observed >= 1.0d
                    ? BigDecimal.ONE.setScale(6)
                    : BigDecimal.ZERO.setScale(6);
        }
        return decimal(Math.max(
                0.0d,
                Math.min(1.0d, (observed - chance) / (1.0d - chance))
        ));
    }

    private static BigDecimal rate(long numerator, long denominator) {
        if (denominator == 0) {
            return BigDecimal.ZERO.setScale(6);
        }
        return decimal((double) numerator / denominator);
    }

    private static long percentile95(List<Long> values) {
        if (values.isEmpty()) {
            return 0;
        }
        List<Long> ordered = values.stream().sorted().toList();
        int index = Math.max(
                0,
                (int) Math.ceil(ordered.size() * 0.95d) - 1
        );
        return ordered.get(index);
    }

    private static BigDecimal decimal(double value) {
        return BigDecimal.valueOf(value)
                .setScale(6, RoundingMode.HALF_UP);
    }

}
