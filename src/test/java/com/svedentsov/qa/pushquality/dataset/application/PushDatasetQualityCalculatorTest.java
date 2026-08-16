package com.svedentsov.qa.pushquality.dataset.application;

import com.svedentsov.qa.pushquality.dataset.application.PushDatasetPort.QualityExample;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.Decision;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetQualityContracts.Prediction;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushDatasetQualityCalculatorTest {

    private final PushDatasetQualityCalculator calculator = new PushDatasetQualityCalculator();
    private final UUID truePositive = UUID.randomUUID();
    private final UUID falsePositive = UUID.randomUUID();
    private final UUID falseNegative = UUID.randomUUID();
    private final UUID trueNegative = UUID.randomUUID();

    @Test
    void calculatesDetectionScoreAndFindingMetrics() {
        var result = calculator.calculate(
            DatasetPurpose.REGRESSION,
            examples(),
            List.of(
                prediction(truePositive, Decision.BLOCK, 0.8, "PII", "EXTRA"),
                prediction(falsePositive, Decision.WARN, null),
                prediction(falseNegative, Decision.PASS, 0.2, "WRONG"),
                prediction(trueNegative, Decision.PASS, null)
            )
        );

        assertThat(result.metrics().evaluated()).isEqualTo(4);
        assertThat(result.metrics().truePositive()).isEqualTo(1);
        assertThat(result.metrics().falsePositive()).isEqualTo(1);
        assertThat(result.metrics().falseNegative()).isEqualTo(1);
        assertThat(result.metrics().trueNegative()).isEqualTo(1);
        assertThat(result.metrics().exactDecisionMatches()).isEqualTo(2);
        assertThat(result.metrics().exactDecisionAccuracy()).isEqualTo(0.5);
        assertThat(result.metrics().accuracy()).isEqualTo(0.5);
        assertThat(result.metrics().precision()).isEqualTo(0.5);
        assertThat(result.metrics().recall()).isEqualTo(0.5);
        assertThat(result.metrics().f1()).isEqualTo(0.5);
        assertThat(result.metrics().scoreMeanAbsoluteError()).isEqualTo(0.15);
        assertThat(result.metrics().findingCodePrecision()).isEqualTo(1.0 / 3.0);
        assertThat(result.metrics().findingCodeRecall()).isEqualTo(0.5);
        assertThat(result.errors()).hasSize(3);
        assertThat(result.oracleRedacted()).isFalse();
    }

    @Test
    void redactsExpectedValuesForHeldOutErrors() {
        var result = calculator.calculate(
            DatasetPurpose.HELD_OUT,
            List.of(new QualityExample(falseNegative, Decision.BLOCK, null, null, List.of("SECRET_CODE"))),
            List.of(prediction(falseNegative, Decision.PASS, null, "WRONG"))
        );

        assertThat(result.oracleRedacted()).isTrue();
        assertThat(result.errors()).isEmpty();
    }

    @Test
    void rejectsPartialOrDuplicatePredictionSets() {
        assertThatThrownBy(() -> calculator.calculate(
            DatasetPurpose.REGRESSION,
            examples(),
            List.of(prediction(truePositive, Decision.BLOCK, null))
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessage("PUSH_DATASET_PREDICTIONS_MUST_MATCH_LABELED_ITEMS");

        assertThatThrownBy(() -> calculator.calculate(
            DatasetPurpose.REGRESSION,
            List.of(new QualityExample(truePositive, Decision.BLOCK, null, null, List.of())),
            List.of(
                prediction(truePositive, Decision.BLOCK, null),
                prediction(truePositive, Decision.BLOCK, null)
            )
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessage("PUSH_DATASET_PREDICTION_DUPLICATE");
    }

    private List<QualityExample> examples() {
        return List.of(
            new QualityExample(truePositive, Decision.BLOCK, 0.9, 1.0, List.of("PII")),
            new QualityExample(falsePositive, Decision.PASS, null, null, List.of()),
            new QualityExample(falseNegative, Decision.WARN, 0.4, 0.6, List.of("RISK")),
            new QualityExample(trueNegative, Decision.PASS, null, null, List.of())
        );
    }

    private static Prediction prediction(UUID itemId, Decision decision, Double score, String... findings) {
        return new Prediction(itemId, decision, score, List.of(findings));
    }
}
