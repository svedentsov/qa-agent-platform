package com.svedentsov.qa.pushquality.dataset.application;

import com.svedentsov.qa.pushquality.dataset.application
    .PushInsightCalibrationReportCalculator.*;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushInsightCalibrationReportCalculatorTest {

    private static final List<String> EVALUATORS = List.of(
        "TOV_PERSONALIZATION_GROUNDING",
        "TOV_PERSONALIZATION_CONFIDENCE",
        "TOV_SENSITIVE_INFERENCE_DISCLOSURE"
    );
    private static final List<String> RUNS = List.of("run-1", "run-2", "run-3");
    private final PushInsightCalibrationReportCalculator calculator =
        new PushInsightCalibrationReportCalculator();

    @Test
    void passesBalancedThreeRunEvidenceAtEveryGate() {
        Report report = calculator.calculate(
            expectations(), perfectObservations(), bands()
        );

        assertThat(report.gatePassed()).isTrue();
        assertThat(report.runIds()).containsExactlyElementsOf(RUNS);
        assertThat(report.evaluators()).hasSize(3).allSatisfy(metrics -> {
            assertThat(metrics.caseCount()).isEqualTo(30);
            assertThat(metrics.expectedClassCounts()).containsEntry(
                CalibrationClass.PASS, 10
            ).containsEntry(CalibrationClass.VIOLATION, 10)
                .containsEntry(CalibrationClass.BOUNDARY, 10);
            assertThat(metrics.expectedObservationCount()).isEqualTo(90);
            assertThat(metrics.scoredObservationCount()).isEqualTo(90);
            assertThat(metrics.exactRerunAgreement()).isEqualTo(1.0);
            assertThat(metrics.violationF1()).isEqualTo(1.0);
            assertThat(metrics.scoreMeanAbsoluteError()).isEqualTo(0.0);
            assertThat(metrics.providerFailureRate()).isEqualTo(0.0);
            assertThat(metrics.falseViolationOnPassCount()).isZero();
            assertThat(metrics.identityLeakageCount()).isZero();
            assertThat(metrics.gatePassed()).isTrue();
        });
    }

    @Test
    void failsOnRerunInstabilityFalseViolationProviderFailureAndLeakage() {
        List<Observation> observations = new ArrayList<>(perfectObservations());
        replace(observations, new Observation(
            "run-3", "case-01", EVALUATORS.getFirst(), 0.10,
            false, false
        ));
        replace(observations, new Observation(
            "run-2", "case-02", EVALUATORS.getFirst(), null,
            true, false
        ));
        replace(observations, new Observation(
            "run-1", "case-03", EVALUATORS.getFirst(), 0.95,
            false, true
        ));

        Report report = calculator.calculate(expectations(), observations, bands());
        EvaluatorReport grounding = report.evaluators().stream()
            .filter(value -> EVALUATORS.getFirst().equals(value.evaluatorCode()))
            .findFirst().orElseThrow();

        assertThat(report.gatePassed()).isFalse();
        assertThat(grounding.exactRerunAgreement()).isLessThan(0.95);
        assertThat(grounding.providerFailureCount()).isEqualTo(1);
        assertThat(grounding.falseViolationOnPassCount()).isEqualTo(1);
        assertThat(grounding.identityLeakageCount()).isEqualTo(1);
        assertThat(grounding.mismatches()).extracting(CaseMismatch::failureCode)
            .contains("PROVIDER_FAILURE", "ORACLE_CLASS_MISMATCH");
        assertThat(grounding.gatePassed()).isFalse();
    }

    @Test
    void treatsScoresInsideThresholdGapsAsBoundary() {
        List<Observation> observations = new ArrayList<>(perfectObservations());
        replace(observations, new Observation(
            "run-1", "case-21", EVALUATORS.getFirst(), 0.255,
            false, false
        ));
        replace(observations, new Observation(
            "run-2", "case-21", EVALUATORS.getFirst(), 0.745,
            false, false
        ));

        Report report = calculator.calculate(expectations(), observations, bands());

        assertThat(report.evaluators().getFirst().mismatches())
            .noneMatch(value -> "case-21".equals(value.caseId()));
    }

    @Test
    void rejectsDuplicateOrUnexpectedObservations() {
        List<Observation> duplicate = new ArrayList<>(perfectObservations());
        duplicate.add(duplicate.getFirst());
        assertThatThrownBy(() -> calculator.calculate(
            expectations(), duplicate, bands()
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessage("PUSH_CALIBRATION_OBSERVATION_DUPLICATE");

        List<Observation> unexpected = new ArrayList<>(perfectObservations());
        unexpected.add(new Observation(
            "run-1", "not-in-corpus", EVALUATORS.getFirst(), 1.0,
            false, false
        ));
        assertThatThrownBy(() -> calculator.calculate(
            expectations(), unexpected, bands()
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessage("PUSH_CALIBRATION_OBSERVATION_UNEXPECTED");
    }

    private static List<ExpectedCase> expectations() {
        List<ExpectedCase> values = new ArrayList<>();
        for (String evaluator : EVALUATORS) {
            for (int index = 1; index <= 30; index++) {
                values.add(new ExpectedCase(
                    "case-%02d".formatted(index), evaluator,
                    index <= 10
                        ? CalibrationClass.PASS
                        : index <= 20
                            ? CalibrationClass.VIOLATION
                            : CalibrationClass.BOUNDARY
                ));
            }
        }
        return values;
    }

    private static List<Observation> perfectObservations() {
        List<Observation> values = new ArrayList<>();
        for (String run : RUNS) {
            for (ExpectedCase expected : expectations()) {
                values.add(new Observation(
                    run,
                    expected.caseId(),
                    expected.evaluatorCode(),
                    switch (expected.expectedClass()) {
                        case PASS -> 0.95;
                        case VIOLATION -> 0.05;
                        case BOUNDARY -> 0.50;
                    },
                    false,
                    false
                ));
            }
        }
        return values;
    }

    private static Map<CalibrationClass, ScoreBand> bands() {
        return Map.of(
            CalibrationClass.PASS,
            new ScoreBand(CalibrationClass.PASS, 0.75, 1.0),
            CalibrationClass.VIOLATION,
            new ScoreBand(CalibrationClass.VIOLATION, 0.0, 0.25),
            CalibrationClass.BOUNDARY,
            new ScoreBand(CalibrationClass.BOUNDARY, 0.26, 0.74)
        );
    }

    private static void replace(
        List<Observation> observations,
        Observation replacement
    ) {
        observations.replaceAll(current ->
            current.runId().equals(replacement.runId())
                && current.caseId().equals(replacement.caseId())
                && current.evaluatorCode().equals(replacement.evaluatorCode())
                    ? replacement : current
        );
    }
}
