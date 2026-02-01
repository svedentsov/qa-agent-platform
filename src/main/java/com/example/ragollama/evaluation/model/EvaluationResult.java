package com.example.ragollama.evaluation.model;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.Map;

@Schema(description = "Результаты полного прогона оценки RAG по 'золотому датасету'")
public record EvaluationResult(
        int totalRecords,
        double retrievalPrecision,
        double retrievalRecall,
        double retrievalF1Score,
        double meanReciprocalRank,
        double ndcgAt5,
        List<String> failures,
        Map<String, RecordResult> details
) {
    @Schema(description = "Результаты оценки для одной записи из датасета")
    public record RecordResult(
            double precision,
            double recall,
            double reciprocalRank,
            double dcgAt5,
            double idcgAt5,
            int expectedCount,
            int retrievedCount,
            int intersectionCount
    ) {
    }
}
