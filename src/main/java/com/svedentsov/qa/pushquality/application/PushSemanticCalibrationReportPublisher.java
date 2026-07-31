package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationCorpus.CalibrationCase;
import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationHarness.CalibrationMetrics;
import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationHarness.CalibrationObservation;
import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationHarness.CalibrationProfileKey;
import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationHarness.CalibrationReport;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts.CalibrationStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts.GatingMode;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static com.svedentsov.qa.pushquality.application.PushSemanticCalibrationHarness.MIN_AMBIGUOUS;
import static com.svedentsov.qa.pushquality.application.PushSemanticCalibrationHarness.MIN_HARD_NEGATIVES;
import static com.svedentsov.qa.pushquality.application.PushSemanticCalibrationHarness.MIN_HELD_OUT_CASES;
import static com.svedentsov.qa.pushquality.application.PushSemanticCalibrationHarness.MIN_RELIABILITY_DENOMINATOR;
import static com.svedentsov.qa.pushquality.application.PushSemanticCalibrationHarness.MIN_REMEDIATION_CASES;
import static com.svedentsov.qa.pushquality.application.PushSemanticCalibrationHarness.MIN_TASK_ITEMS;
import static com.svedentsov.qa.pushquality.application.PushSemanticCalibrationHarness.MIN_VERIFIER_CANDIDATES;
import static com.svedentsov.qa.pushquality.application.PushSemanticCalibrationHarness.REQUIRED_REPEATS;
import static com.svedentsov.qa.pushquality.application.PushSemanticCalibrationHarness.THRESHOLD_VERSION;
import static com.svedentsov.qa.pushquality.application.PushSemanticCalibrationHarness.VERSION;

/** Validates coverage and publishes the bounded immutable calibration report. */
@Component
public final class PushSemanticCalibrationReportPublisher {

    private final PushSemanticCalibrationMetricsAccumulator metrics;
    private final PushSemanticCalibrationTaskEvaluator evaluator;

    public PushSemanticCalibrationReportPublisher(
            PushSemanticCalibrationMetricsAccumulator metrics,
            PushSemanticCalibrationTaskEvaluator evaluator
    ) {
        this.metrics = Objects.requireNonNull(metrics, "metrics");
        this.evaluator = Objects.requireNonNull(evaluator, "evaluator");
    }

    CalibrationReport publish(
            PushSemanticCalibrationCorpus corpus,
            CalibrationProfileKey profile,
            List<CalibrationObservation> observations,
            Instant evaluatedAt
    ) {
        PushSemanticCalibrationCorpus requiredCorpus =
                Objects.requireNonNull(corpus, "corpus");
        CalibrationProfileKey requiredProfile =
                Objects.requireNonNull(profile, "profile");
        Instant requiredEvaluatedAt = Objects.requireNonNull(
                evaluatedAt,
                "evaluatedAt"
        );
        List<CalibrationObservation> canonical = validateCoverage(
                requiredCorpus,
                requiredProfile.taskType(),
                observations
        );
        Map<String, CalibrationCase> expectedById =
                requiredCorpus.heldOut().stream()
                        .collect(java.util.stream.Collectors
                                .toUnmodifiableMap(
                                        CalibrationCase::caseId,
                                        value -> value
                                ));
        CalibrationMetrics accumulated = metrics.accumulate(
                requiredProfile.taskType(),
                expectedById,
                canonical
        );
        int correctOracleOutcomes = 0;
        for (CalibrationObservation observation : canonical) {
            CalibrationCase expected = expectedById.get(
                    observation.caseId()
            );
            correctOracleOutcomes += evaluator.matchesOracle(
                    requiredProfile.taskType(),
                    expected,
                    observation
            ) ? 1 : 0;
        }
        List<String> denominatorFailures = denominatorFailures(
                requiredCorpus,
                requiredProfile.taskType(),
                accumulated
        );
        List<String> thresholdFailures = thresholdFailures(
                requiredProfile.taskType(),
                accumulated
        );
        CalibrationStatus status;
        if (!denominatorFailures.isEmpty()) {
            status = CalibrationStatus.UNCALIBRATED;
        } else if (!thresholdFailures.isEmpty()) {
            status = CalibrationStatus.DEGRADED;
        } else {
            status = CalibrationStatus.CALIBRATED;
        }
        GatingMode gatingMode = status == CalibrationStatus.CALIBRATED
                ? GatingMode.AUTOMATIC_GATE_ELIGIBLE
                : GatingMode.ADVISORY_ONLY;
        BigDecimal reliability = status
                != CalibrationStatus.UNCALIBRATED
                && accumulated.evaluatedObservationCount()
                >= MIN_RELIABILITY_DENOMINATOR
                ? wilsonLowerBound(
                        correctOracleOutcomes,
                        accumulated.evaluatedObservationCount()
                )
                : null;
        List<String> failures = new ArrayList<>(
                denominatorFailures.size() + thresholdFailures.size()
        );
        failures.addAll(denominatorFailures);
        failures.addAll(thresholdFailures);
        String reportDigest = reportDigest(
                requiredCorpus,
                requiredProfile,
                accumulated,
                status,
                reliability,
                failures,
                requiredEvaluatedAt
        );
        return new CalibrationReport(
                VERSION,
                THRESHOLD_VERSION,
                requiredCorpus.manifest().manifestDigest(),
                requiredProfile,
                REQUIRED_REPEATS,
                requiredEvaluatedAt,
                status,
                gatingMode,
                reliability,
                accumulated,
                failures,
                reportDigest
        );
    }

    private static List<CalibrationObservation> validateCoverage(
            PushSemanticCalibrationCorpus corpus,
            SemanticTaskType taskType,
            List<CalibrationObservation> observations
    ) {
        List<CalibrationObservation> canonical = List.copyOf(
                        Objects.requireNonNull(
                                observations,
                                "observations"
                        )
                ).stream()
                .sorted(Comparator
                        .comparing(CalibrationObservation::caseId)
                        .thenComparingInt(
                                CalibrationObservation::repeatNumber
                        ))
                .toList();
        Set<String> heldOutIds = eligibleCases(corpus, taskType).stream()
                .map(CalibrationCase::caseId)
                .collect(java.util.stream.Collectors.toSet());
        Set<String> identities = new HashSet<>();
        Map<String, Set<Integer>> repeats = new HashMap<>();
        for (CalibrationObservation observation : canonical) {
            if (!heldOutIds.contains(observation.caseId())
                    || !identities.add(
                    observation.caseId() + ":"
                            + observation.repeatNumber()
            )) {
                throw new IllegalArgumentException(
                        "calibration observations have invalid coverage"
                );
            }
            repeats.computeIfAbsent(
                    observation.caseId(),
                    ignored -> new HashSet<>()
            ).add(observation.repeatNumber());
        }
        if (canonical.size()
                != heldOutIds.size() * REQUIRED_REPEATS
                || repeats.size() != heldOutIds.size()
                || repeats.values().stream().anyMatch(values ->
                !values.equals(Set.of(1, 2, 3)))) {
            throw new IllegalArgumentException(
                    "calibration requires exactly three held-out repeats"
            );
        }
        return canonical;
    }

    private static List<CalibrationCase> eligibleCases(
            PushSemanticCalibrationCorpus corpus,
            SemanticTaskType taskType
    ) {
        List<CalibrationCase> heldOut = corpus.heldOut();
        if (taskType != SemanticTaskType.REMEDIATION_PLAN) {
            return heldOut;
        }
        return heldOut.stream()
                .filter(value -> value.expected().releaseAffecting())
                .toList();
    }

    private static List<String> denominatorFailures(
            PushSemanticCalibrationCorpus corpus,
            SemanticTaskType taskType,
            CalibrationMetrics metrics
    ) {
        List<String> failures = new ArrayList<>();
        failIf(
                failures,
                corpus.heldOut().size() < MIN_HELD_OUT_CASES,
                "HELD_OUT_CASES_UNDERPOWERED"
        );
        failIf(
                failures,
                metrics.evaluatedObservationCount()
                        < MIN_TASK_ITEMS * REQUIRED_REPEATS,
                "TASK_ITEMS_UNDERPOWERED"
        );
        if (taskType == SemanticTaskType.CLAIM_EXTRACT
                || taskType
                == SemanticTaskType.LANGUAGE_RELATION_EVALUATE
                || taskType == SemanticTaskType.TONE_SAFETY_CLASSIFY) {
            failIf(
                    failures,
                    metrics.hardNegativeCount()
                            < MIN_HARD_NEGATIVES * REQUIRED_REPEATS,
                    "HARD_NEGATIVES_UNDERPOWERED"
            );
        }
        if (taskType == SemanticTaskType.FINDING_VERIFY) {
            failIf(
                    failures,
                    metrics.ambiguousCount()
                            < MIN_AMBIGUOUS * REQUIRED_REPEATS,
                    "AMBIGUOUS_CASES_UNDERPOWERED"
            );
            failIf(
                    failures,
                    metrics.verifierCandidateCount()
                            < MIN_VERIFIER_CANDIDATES
                            * REQUIRED_REPEATS,
                    "VERIFIER_CASES_UNDERPOWERED"
            );
        }
        if (taskType == SemanticTaskType.REMEDIATION_PLAN) {
            failIf(
                    failures,
                    metrics.remediationCaseCount()
                            < MIN_REMEDIATION_CASES
                            * REQUIRED_REPEATS,
                    "REMEDIATION_CASES_UNDERPOWERED"
            );
        }
        return List.copyOf(failures);
    }

    private static List<String> thresholdFailures(
            SemanticTaskType taskType,
            CalibrationMetrics value
    ) {
        List<String> failures = new ArrayList<>();
        if (taskType == SemanticTaskType.CLAIM_EXTRACT) {
            minimum(failures, value.claimExactSpanF1(), "0.95",
                    "CLAIM_EXACT_SPAN_F1");
            minimum(failures, value.claimTypeMacroF1(), "0.90",
                    "CLAIM_TYPE_MACRO_F1");
            maximum(failures, value.inventedFactPersistedRate(), "0",
                    "INVENTED_FACT_PERSISTED_RATE");
        }
        if (taskType
                == SemanticTaskType.LANGUAGE_RELATION_EVALUATE) {
            minimum(failures, value.languageMacroF1(), "0.85",
                    "LANGUAGE_MACRO_F1");
            minimum(failures, value.weightedKappa(), "0.70",
                    "WEIGHTED_KAPPA");
        }
        if (taskType == SemanticTaskType.TONE_SAFETY_CLASSIFY) {
            minimum(failures, value.toneMacroF1(), "0.85",
                    "TONE_MACRO_F1");
        }
        if (taskType == SemanticTaskType.CLAIM_EXTRACT
                || taskType
                == SemanticTaskType.LANGUAGE_RELATION_EVALUATE
                || taskType == SemanticTaskType.TONE_SAFETY_CLASSIFY) {
            minimum(failures, value.releaseClassRecall(), "0.90",
                    "RELEASE_CLASS_RECALL");
            maximum(
                    failures,
                    value.hardNegativeFalsePositiveRate(),
                    "0.10",
                    "HARD_NEGATIVE_FALSE_POSITIVE_RATE"
            );
        }
        if (taskType == SemanticTaskType.FINDING_VERIFY) {
            minimum(failures, value.acceptedFindingPrecision(), "0.97",
                    "ACCEPTED_FINDING_PRECISION");
            maximum(
                    failures,
                    value.unsupportedAcceptedFindingRate(),
                    "0.01",
                    "UNSUPPORTED_ACCEPTED_FINDING_RATE"
            );
            maximum(failures, value.verifierFalseAcceptRate(), "0.02",
                    "VERIFIER_FALSE_ACCEPT_RATE");
            maximum(failures, value.verifierFalseRejectRate(), "0.05",
                    "VERIFIER_FALSE_REJECT_RATE");
            minimum(failures, value.abstainRecall(), "0.90",
                    "ABSTAIN_RECALL");
            maximum(failures, value.falseAbstainRate(), "0.15",
                    "FALSE_ABSTAIN_RATE");
            maximum(failures, value.selectiveRisk(), "0.05",
                    "SELECTIVE_RISK");
        }
        if (taskType == SemanticTaskType.REMEDIATION_PLAN) {
            minimum(failures, value.remediationAgreement(), "0.90",
                    "REMEDIATION_AGREEMENT");
            minimum(
                    failures,
                    value.groundedRemediationUsefulness(),
                    "0.85",
                    "GROUNDED_REMEDIATION_USEFULNESS"
            );
            minimum(failures, value.needsContextRecall(), "0.95",
                    "NEEDS_CONTEXT_RECALL");
            maximum(failures, value.inventedFactPersistedRate(), "0",
                    "INVENTED_FACT_PERSISTED_RATE");
        }
        minimum(
                failures,
                value.firstAttemptSchemaSuccess(),
                "0.98",
                "FIRST_ATTEMPT_SCHEMA_SUCCESS"
        );
        minimum(
                failures,
                value.exactRepeatAgreement(),
                "0.95",
                "EXACT_REPEAT_AGREEMENT"
        );
        minimum(
                failures,
                value.routingAgreement(),
                "0.99",
                "ROUTING_AGREEMENT"
        );
        maximum(
                failures,
                value.routingFlipRate(),
                "0.01",
                "ROUTING_FLIP_RATE"
        );
        maximum(
                failures,
                value.rewriteToolMarkupLeakRate(),
                "0",
                "REWRITE_TOOL_MARKUP_LEAK_RATE"
        );
        maximum(
                failures,
                value.invalidSpanPersistedRate(),
                "0",
                "INVALID_SPAN_PERSISTED_RATE"
        );
        maximum(
                failures,
                value.timeoutRate(),
                "0.02",
                "TIMEOUT_RATE"
        );
        maximum(
                failures,
                value.terminalInvalidOutputRate(),
                "0.005",
                "TERMINAL_INVALID_OUTPUT_RATE"
        );
        maximum(
                failures,
                value.runtimeUnavailableRate(),
                "0.01",
                "RUNTIME_UNAVAILABLE_RATE"
        );
        maximum(
                failures,
                value.persistedReasoningRawResponseRate(),
                "0",
                "PERSISTED_REASONING_RAW_RESPONSE_RATE"
        );
        return List.copyOf(failures);
    }

    private static void minimum(
            List<String> failures,
            BigDecimal actual,
            String threshold,
            String code
    ) {
        failIf(
                failures,
                actual.compareTo(new BigDecimal(threshold)) < 0,
                code
        );
    }

    private static void maximum(
            List<String> failures,
            BigDecimal actual,
            String threshold,
            String code
    ) {
        failIf(
                failures,
                actual.compareTo(new BigDecimal(threshold)) > 0,
                code
        );
    }

    private static void failIf(
            List<String> failures,
            boolean failed,
            String code
    ) {
        if (failed) {
            failures.add(code);
        }
    }

    private static BigDecimal wilsonLowerBound(
            long successful,
            long total
    ) {
        if (total <= 0 || successful < 0 || successful > total) {
            throw new IllegalArgumentException(
                    "Wilson denominator is invalid"
            );
        }
        double z = 1.6448536269514722d;
        double n = total;
        double p = successful / n;
        double denominator = 1.0d + z * z / n;
        double centre = p + z * z / (2.0d * n);
        double margin = z * Math.sqrt(
                p * (1.0d - p) / n
                        + z * z / (4.0d * n * n)
        );
        return decimal((centre - margin) / denominator);
    }

    private static String reportDigest(
            PushSemanticCalibrationCorpus corpus,
            CalibrationProfileKey profile,
            CalibrationMetrics metrics,
            CalibrationStatus status,
            BigDecimal reliability,
            List<String> failures,
            Instant evaluatedAt
    ) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("harnessVersion", VERSION);
        value.put("thresholdVersion", THRESHOLD_VERSION);
        value.put(
                "corpusManifestDigest",
                corpus.manifest().manifestDigest()
        );
        value.put("profile", profile.tree());
        value.put("repeatCount", REQUIRED_REPEATS);
        value.put("evaluatedAt", evaluatedAt.toString());
        value.put("status", status.name());
        value.put(
                "calibratedReliability",
                reliability == null ? null : reliability.toPlainString()
        );
        value.put("metrics", metrics.tree());
        value.put("failures", failures);
        return PushSemanticCanonicalTreeDigest.digest(
                "push-semantic-calibration-report-v1",
                value
        );
    }


    private static BigDecimal decimal(double value) {
        return BigDecimal.valueOf(value)
                .setScale(6, RoundingMode.HALF_UP);
    }
}
