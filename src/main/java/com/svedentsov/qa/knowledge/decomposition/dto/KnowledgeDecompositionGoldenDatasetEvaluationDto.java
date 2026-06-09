package com.svedentsov.qa.knowledge.decomposition.dto;

import java.util.List;

public record KnowledgeDecompositionGoldenDatasetEvaluationDto(
        String matchedDatasetId,
        String matchedDatasetName,
        Double expectedTypeCoverage,
        List<String> missingExpectedTypes,
        Double expectedCategoryCoverage,
        List<String> missingExpectedCategories,
        Boolean duplicateRatePassed,
        Boolean traceabilityPassed,
        List<String> recommendations
) {
}
