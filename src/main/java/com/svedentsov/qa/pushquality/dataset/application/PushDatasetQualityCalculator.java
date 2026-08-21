package com.svedentsov.qa.pushquality.dataset.application;

import com.svedentsov.qa.pushquality.dataset.application.PushDatasetPort.QualityExample;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetQualityContracts.*;
import org.springframework.stereotype.Component;

import java.util.*;

import static com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.Decision;

@Component
public final class PushDatasetQualityCalculator {

    public Calculation calculate(
        DatasetPurpose purpose,
        List<QualityExample> examples,
        List<Prediction> predictions
    ) {
        Map<UUID, Prediction> byItem = new LinkedHashMap<>();
        for (Prediction prediction : predictions) {
            if (prediction == null || prediction.itemId() == null
                || prediction.decision() == null) {
                throw new IllegalArgumentException("PUSH_DATASET_PREDICTION_INVALID");
            }
            if (prediction.score() != null
                && (prediction.score() < 0.0 || prediction.score() > 1.0)) {
                throw new IllegalArgumentException("PUSH_DATASET_PREDICTION_SCORE_INVALID");
            }
            if (byItem.putIfAbsent(prediction.itemId(), prediction) != null) {
                throw new IllegalArgumentException("PUSH_DATASET_PREDICTION_DUPLICATE");
            }
        }
        Set<UUID> expectedIds = new LinkedHashSet<>();
        examples.forEach(example -> expectedIds.add(example.itemId()));
        if (!expectedIds.equals(byItem.keySet())) {
            throw new IllegalArgumentException("PUSH_DATASET_PREDICTIONS_MUST_MATCH_LABELED_ITEMS");
        }

        int tp = 0;
        int fp = 0;
        int tn = 0;
        int fn = 0;
        int abstained = 0;
        int exactDecisionMatches = 0;
        double scoreError = 0.0;
        int scoreCount = 0;
        int findingIntersection = 0;
        int predictedFindingCount = 0;
        int expectedFindingCount = 0;
        List<ErrorDetail> errors = new ArrayList<>();
        boolean redact = purpose == DatasetPurpose.HELD_OUT
            || purpose == DatasetPurpose.PRODUCTION_MONITORING
            || purpose == DatasetPurpose.SCREENING;

        for (QualityExample example : examples) {
            Prediction prediction = byItem.get(example.itemId());
            boolean expectedPositive = positive(example.expectedDecision());
            boolean predictedPositive = positive(prediction.decision());
            if (prediction.decision() == example.expectedDecision()) {
                exactDecisionMatches++;
            }
            if (prediction.decision() == Decision.ABSTAIN) {
                abstained++;
            } else if (expectedPositive && predictedPositive) {
                tp++;
            } else if (!expectedPositive && predictedPositive) {
                fp++;
            } else if (!expectedPositive) {
                tn++;
            } else {
                fn++;
            }

            Set<String> expectedCodes = normalized(example.findingCodes());
            Set<String> predictedCodes = normalized(prediction.findingCodes());
            Set<String> missing = new TreeSet<>(expectedCodes);
            missing.removeAll(predictedCodes);
            Set<String> unexpected = new TreeSet<>(predictedCodes);
            unexpected.removeAll(expectedCodes);
            Set<String> intersection = new HashSet<>(expectedCodes);
            intersection.retainAll(predictedCodes);
            findingIntersection += intersection.size();
            predictedFindingCount += predictedCodes.size();
            expectedFindingCount += expectedCodes.size();

            if (prediction.score() != null
                && (example.minimumScore() != null || example.maximumScore() != null)) {
                double error = 0.0;
                if (example.minimumScore() != null
                    && prediction.score() < example.minimumScore()) {
                    error = example.minimumScore() - prediction.score();
                }
                if (example.maximumScore() != null
                    && prediction.score() > example.maximumScore()) {
                    error = prediction.score() - example.maximumScore();
                }
                scoreError += error;
                scoreCount++;
            }

            if (prediction.decision() != example.expectedDecision()
                || !missing.isEmpty() || !unexpected.isEmpty()) {
                if (!redact) {
                    errors.add(new ErrorDetail(
                        example.itemId(), prediction.decision(),
                        example.expectedDecision(), false,
                        List.copyOf(missing), List.copyOf(unexpected)
                    ));
                }
            }
        }

        int evaluated = examples.size();
        int decided = Math.max(0, evaluated - abstained);
        double precision = ratio(tp, tp + fp);
        double recall = ratio(tp, tp + fn);
        QualityMetrics metrics = new QualityMetrics(
            evaluated, tp, fp, tn, fn, abstained,
            exactDecisionMatches, ratio(exactDecisionMatches, evaluated),
            ratio(tp + tn, decided),
            precision,
            recall,
            precision + recall == 0.0
                ? 0.0
                : 2.0 * precision * recall / (precision + recall),
            scoreCount == 0 ? null : scoreError / scoreCount,
            ratio(findingIntersection, predictedFindingCount),
            ratio(findingIntersection, expectedFindingCount)
        );
        return new Calculation(metrics, List.copyOf(errors), redact);
    }

    private static boolean positive(Decision decision) {
        return decision != Decision.PASS && decision != Decision.ABSTAIN;
    }

    private static Set<String> normalized(List<String> values) {
        if (values == null) {
            return Set.of();
        }
        Set<String> normalized = new TreeSet<>();
        values.stream()
            .filter(Objects::nonNull)
            .map(String::trim)
            .filter(value -> !value.isEmpty())
            .forEach(normalized::add);
        return normalized;
    }

    private static double ratio(int numerator, int denominator) {
        return denominator == 0 ? 0.0 : (double) numerator / denominator;
    }

    public record Calculation(
        QualityMetrics metrics,
        List<ErrorDetail> errors,
        boolean oracleRedacted
    ) {
    }
}
