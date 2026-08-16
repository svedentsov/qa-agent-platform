package com.svedentsov.qa.pushquality.dataset.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.Decision;

public final class PushDatasetQualityContracts {

    private PushDatasetQualityContracts() {
    }

    public record Prediction(
        UUID itemId,
        Decision decision,
        Double score,
        List<String> findingCodes
    ) {
        public Prediction {
            findingCodes = findingCodes == null ? List.of() : List.copyOf(findingCodes);
        }
    }

    public record CalculateQualityRequest(
        String evaluatorCode,
        String evaluatorVersion,
        List<Prediction> predictions
    ) {
        public CalculateQualityRequest {
            predictions = predictions == null ? List.of() : List.copyOf(predictions);
        }
    }

    public record QualityMetrics(
        int evaluated,
        int truePositive,
        int falsePositive,
        int trueNegative,
        int falseNegative,
        int abstained,
        int exactDecisionMatches,
        double exactDecisionAccuracy,
        double accuracy,
        double precision,
        double recall,
        double f1,
        Double scoreMeanAbsoluteError,
        double findingCodePrecision,
        double findingCodeRecall
    ) {
    }

    public record ErrorDetail(
        UUID itemId,
        Decision predictedDecision,
        Decision expectedDecision,
        boolean oracleRedacted,
        List<String> missingFindingCodes,
        List<String> unexpectedFindingCodes
    ) {
    }

    public record QualityRun(
        UUID id,
        UUID datasetId,
        long datasetRevision,
        String evaluatorCode,
        String evaluatorVersion,
        String predictionsSha256,
        QualityMetrics metrics,
        List<ErrorDetail> errors,
        boolean oracleRedacted,
        Instant createdAt,
        Instant completedAt
    ) {
    }
}
