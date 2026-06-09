package com.svedentsov.qa.knowledge.decomposition.dto;

import java.util.List;
import java.util.Map;

public record KnowledgeDecompositionQualitySummaryDto(
        String qualityStatus,
        Double qualityScore,
        Integer totalFragments,
        Integer testModelSourceCount,
        Double averageConfidence,
        Double averageTestability,
        Double averageRisk,
        Map<String, Long> countsByType,
        Map<String, Long> countsByCategory,
        Integer missingCategoryCount,
        Integer categoryValidationIssueCount,
        List<KnowledgeDecompositionCategoryQualityDto> categoryQuality,
        Integer reviewPendingCount,
        Integer reviewAcceptedCount,
        Integer reviewRejectedCount,
        Integer needsChangesCount,
        Integer highRiskCount,
        Integer lowTestabilityCount,
        Integer missingCitationCount,
        Integer duplicateCount,
        Double duplicateRate,
        Double citationIntegrity,
        Double estimatedLlmCost,
        String extractionMode,
        Boolean fallbackUsed,
        List<String> blockingIssues,
        List<String> warnings,
        List<String> recommendations
) {
}
