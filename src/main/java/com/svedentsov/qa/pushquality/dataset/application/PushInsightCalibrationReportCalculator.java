package com.svedentsov.qa.pushquality.dataset.application;

import org.springframework.stereotype.Component;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Calculates the release evidence for insight-aware numeric evaluators without
 * inventing a product verdict for their persisted result. Classification is a
 * calibration-only projection of the numeric score into the frozen corpus
 * bands.
 */
@Component
public final class PushInsightCalibrationReportCalculator {

    private static final int MINIMUM_RUNS = 3;
    private static final int MINIMUM_CASES_PER_CLASS = 10;
    private static final double MINIMUM_RERUN_AGREEMENT = 0.95;
    private static final double MINIMUM_VIOLATION_F1 = 0.90;
    private static final double MAXIMUM_SCORE_MAE = 0.10;
    private static final double MAXIMUM_PROVIDER_FAILURE_RATE = 0.01;

    public Report calculate(
        Collection<ExpectedCase> expectations,
        Collection<Observation> observations,
        Map<CalibrationClass, ScoreBand> scoreBands
    ) {
        Objects.requireNonNull(expectations, "expectations");
        Objects.requireNonNull(observations, "observations");
        ScoreBands bands = validateBands(scoreBands);
        Map<CaseKey, ExpectedCase> expectedByKey = unique(
            expectations, ExpectedCase::key, "PUSH_CALIBRATION_EXPECTATION_DUPLICATE"
        );
        if (expectedByKey.isEmpty()) {
            throw new IllegalArgumentException("PUSH_CALIBRATION_EXPECTATIONS_EMPTY");
        }
        Map<ObservationKey, Observation> observedByKey = unique(
            observations, Observation::key, "PUSH_CALIBRATION_OBSERVATION_DUPLICATE"
        );
        if (observedByKey.values().stream().anyMatch(observation ->
            !expectedByKey.containsKey(observation.caseKey()))) {
            throw new IllegalArgumentException("PUSH_CALIBRATION_OBSERVATION_UNEXPECTED");
        }

        SortedSet<String> runIds = observedByKey.values().stream()
            .map(Observation::runId)
            .collect(Collectors.toCollection(TreeSet::new));
        SortedSet<String> evaluatorCodes = expectedByKey.values().stream()
            .map(ExpectedCase::evaluatorCode)
            .collect(Collectors.toCollection(TreeSet::new));
        List<EvaluatorReport> evaluators = evaluatorCodes.stream()
            .map(code -> evaluatorReport(
                code, runIds, expectedByKey, observedByKey, bands
            ))
            .toList();
        return new Report(
            List.copyOf(runIds),
            evaluators,
            runIds.size() >= MINIMUM_RUNS
                && evaluators.stream().allMatch(EvaluatorReport::gatePassed)
        );
    }

    private static EvaluatorReport evaluatorReport(
        String evaluatorCode,
        SortedSet<String> runIds,
        Map<CaseKey, ExpectedCase> expectedByKey,
        Map<ObservationKey, Observation> observedByKey,
        ScoreBands bands
    ) {
        List<ExpectedCase> expected = expectedByKey.values().stream()
            .filter(value -> evaluatorCode.equals(value.evaluatorCode()))
            .sorted(Comparator.comparing(ExpectedCase::caseId))
            .toList();
        EnumMap<CalibrationClass, Integer> classCounts = new EnumMap<>(
            CalibrationClass.class
        );
        Arrays.stream(CalibrationClass.values()).forEach(value ->
            classCounts.put(value, 0)
        );
        expected.forEach(value -> classCounts.compute(
            value.expectedClass(), (ignored, count) -> count + 1
        ));

        int expectedObservationCount = expected.size() * runIds.size();
        int providerFailures = 0;
        int identityLeakages = 0;
        int truePositive = 0;
        int falsePositive = 0;
        int falseNegative = 0;
        int falseViolationOnPass = 0;
        int scored = 0;
        double scoreError = 0.0;
        int stableCases = 0;
        List<CaseMismatch> mismatches = new ArrayList<>();

        for (ExpectedCase expectation : expected) {
            Set<CalibrationClass> rerunClasses = EnumSet.noneOf(
                CalibrationClass.class
            );
            boolean completeAcrossRuns = true;
            for (String runId : runIds) {
                Observation observation = observedByKey.get(new ObservationKey(
                    runId, expectation.caseId(), evaluatorCode
                ));
                if (observation == null || observation.providerFailed()
                    || observation.score() == null) {
                    providerFailures++;
                    completeAcrossRuns = false;
                    mismatches.add(new CaseMismatch(
                        runId, expectation.caseId(), evaluatorCode,
                        expectation.expectedClass(), null,
                        observation == null
                            ? "MISSING_OBSERVATION"
                            : "PROVIDER_FAILURE"
                    ));
                    if (observation != null && observation.identityLeakage()) {
                        identityLeakages++;
                    }
                    continue;
                }
                if (observation.score() < 0.0 || observation.score() > 1.0) {
                    throw new IllegalArgumentException(
                        "PUSH_CALIBRATION_SCORE_OUT_OF_RANGE"
                    );
                }
                if (observation.identityLeakage()) {
                    identityLeakages++;
                }
                CalibrationClass predicted = bands.classify(observation.score());
                rerunClasses.add(predicted);
                scored++;
                scoreError += bands.forClass(expectation.expectedClass())
                    .distance(observation.score());

                boolean expectedViolation = expectation.expectedClass()
                    == CalibrationClass.VIOLATION;
                boolean predictedViolation = predicted
                    == CalibrationClass.VIOLATION;
                if (expectedViolation && predictedViolation) truePositive++;
                if (!expectedViolation && predictedViolation) falsePositive++;
                if (expectedViolation && !predictedViolation) falseNegative++;
                if (expectation.expectedClass() == CalibrationClass.PASS
                    && predictedViolation) {
                    falseViolationOnPass++;
                }
                if (predicted != expectation.expectedClass()) {
                    mismatches.add(new CaseMismatch(
                        runId, expectation.caseId(), evaluatorCode,
                        expectation.expectedClass(), predicted,
                        "ORACLE_CLASS_MISMATCH"
                    ));
                }
            }
            if (completeAcrossRuns && rerunClasses.size() == 1) {
                stableCases++;
            }
        }

        double precision = ratio(truePositive, truePositive + falsePositive);
        double recall = ratio(truePositive, truePositive + falseNegative);
        double f1 = precision + recall == 0.0
            ? 0.0
            : 2.0 * precision * recall / (precision + recall);
        double agreement = ratio(stableCases, expected.size());
        double failureRate = ratio(providerFailures, expectedObservationCount);
        double mae = scored == 0 ? 1.0 : scoreError / scored;
        boolean balanced = Arrays.stream(CalibrationClass.values()).allMatch(
            value -> classCounts.get(value) >= MINIMUM_CASES_PER_CLASS
        );
        boolean gatePassed = runIds.size() >= MINIMUM_RUNS
            && balanced
            && agreement >= MINIMUM_RERUN_AGREEMENT
            && f1 >= MINIMUM_VIOLATION_F1
            && mae <= MAXIMUM_SCORE_MAE
            && failureRate < MAXIMUM_PROVIDER_FAILURE_RATE
            && falseViolationOnPass == 0
            && identityLeakages == 0;
        return new EvaluatorReport(
            evaluatorCode,
            expected.size(),
            Map.copyOf(classCounts),
            expectedObservationCount,
            scored,
            stableCases,
            agreement,
            truePositive,
            falsePositive,
            falseNegative,
            precision,
            recall,
            f1,
            mae,
            providerFailures,
            failureRate,
            falseViolationOnPass,
            identityLeakages,
            List.copyOf(mismatches),
            gatePassed
        );
    }

    private static ScoreBands validateBands(
        Map<CalibrationClass, ScoreBand> requested
    ) {
        if (requested == null
            || !requested.keySet().equals(EnumSet.allOf(CalibrationClass.class))) {
            throw new IllegalArgumentException("PUSH_CALIBRATION_SCORE_BANDS_INVALID");
        }
        EnumMap<CalibrationClass, ScoreBand> copy = new EnumMap<>(
            CalibrationClass.class
        );
        requested.forEach((classification, band) -> {
            if (band == null || band.minimum() < 0.0
                || band.maximum() > 1.0 || band.minimum() > band.maximum()
                || classification != band.classification()) {
                throw new IllegalArgumentException(
                    "PUSH_CALIBRATION_SCORE_BANDS_INVALID"
                );
            }
            copy.put(classification, band);
        });
        List<ScoreBand> sorted = copy.values().stream()
            .sorted(Comparator.comparingDouble(ScoreBand::minimum))
            .toList();
        for (int index = 1; index < sorted.size(); index++) {
            if (sorted.get(index - 1).maximum() >= sorted.get(index).minimum()) {
                throw new IllegalArgumentException(
                    "PUSH_CALIBRATION_SCORE_BANDS_OVERLAP"
                );
            }
        }
        if (sorted.getFirst().minimum() != 0.0
            || sorted.getLast().maximum() != 1.0) {
            throw new IllegalArgumentException("PUSH_CALIBRATION_SCORE_BANDS_INVALID");
        }
        return new ScoreBands(copy, sorted);
    }

    private static <T, K> Map<K, T> unique(
        Collection<T> values,
        Function<T, K> key,
        String duplicateError
    ) {
        Map<K, T> result = new LinkedHashMap<>();
        for (T value : values) {
            if (value == null || result.putIfAbsent(key.apply(value), value) != null) {
                throw new IllegalArgumentException(duplicateError);
            }
        }
        return result;
    }

    private static double ratio(int numerator, int denominator) {
        return denominator == 0 ? 0.0 : (double) numerator / denominator;
    }

    public enum CalibrationClass { PASS, VIOLATION, BOUNDARY }

    public record ScoreBand(
        CalibrationClass classification,
        double minimum,
        double maximum
    ) {
        double distance(double score) {
            if (score < minimum) return minimum - score;
            if (score > maximum) return score - maximum;
            return 0.0;
        }
    }

    public record ExpectedCase(
        String caseId,
        String evaluatorCode,
        CalibrationClass expectedClass
    ) {
        public ExpectedCase {
            caseId = required(caseId, "caseId");
            evaluatorCode = required(evaluatorCode, "evaluatorCode");
            Objects.requireNonNull(expectedClass, "expectedClass");
        }

        CaseKey key() {
            return new CaseKey(caseId, evaluatorCode);
        }
    }

    public record Observation(
        String runId,
        String caseId,
        String evaluatorCode,
        Double score,
        boolean providerFailed,
        boolean identityLeakage
    ) {
        public Observation {
            runId = required(runId, "runId");
            caseId = required(caseId, "caseId");
            evaluatorCode = required(evaluatorCode, "evaluatorCode");
        }

        ObservationKey key() {
            return new ObservationKey(runId, caseId, evaluatorCode);
        }

        CaseKey caseKey() {
            return new CaseKey(caseId, evaluatorCode);
        }
    }

    public record CaseMismatch(
        String runId,
        String caseId,
        String evaluatorCode,
        CalibrationClass expectedClass,
        CalibrationClass actualClass,
        String failureCode
    ) {
    }

    public record EvaluatorReport(
        String evaluatorCode,
        int caseCount,
        Map<CalibrationClass, Integer> expectedClassCounts,
        int expectedObservationCount,
        int scoredObservationCount,
        int stableCaseCount,
        double exactRerunAgreement,
        int violationTruePositive,
        int violationFalsePositive,
        int violationFalseNegative,
        double violationPrecision,
        double violationRecall,
        double violationF1,
        double scoreMeanAbsoluteError,
        int providerFailureCount,
        double providerFailureRate,
        int falseViolationOnPassCount,
        int identityLeakageCount,
        List<CaseMismatch> mismatches,
        boolean gatePassed
    ) {
    }

    public record Report(
        List<String> runIds,
        List<EvaluatorReport> evaluators,
        boolean gatePassed
    ) {
    }

    private record CaseKey(String caseId, String evaluatorCode) {
    }

    private record ObservationKey(
        String runId,
        String caseId,
        String evaluatorCode
    ) {
    }

    private record ScoreBands(
        Map<CalibrationClass, ScoreBand> byClass,
        List<ScoreBand> sorted
    ) {
        ScoreBand forClass(CalibrationClass classification) {
            return byClass.get(classification);
        }

        CalibrationClass classify(double score) {
            ScoreBand violation = forClass(CalibrationClass.VIOLATION);
            ScoreBand pass = forClass(CalibrationClass.PASS);
            if (score <= violation.maximum()) {
                return CalibrationClass.VIOLATION;
            }
            if (score >= pass.minimum()) {
                return CalibrationClass.PASS;
            }
            return CalibrationClass.BOUNDARY;
        }
    }

    private static String required(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value.trim();
    }
}
