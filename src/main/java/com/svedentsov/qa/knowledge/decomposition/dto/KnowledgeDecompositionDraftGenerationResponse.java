package com.svedentsov.qa.knowledge.decomposition.dto;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public record KnowledgeDecompositionDraftGenerationResponse(
        UUID runId,
        UUID draftId,
        UUID projectId,
        Integer sourceFragmentCount,
        Integer draftItemCount,
        Integer fullTestCaseCount,
        Map<String, Long> countsByFragmentType,
        List<DraftItem> draftItems,
        List<FullTestCaseDraft> testCases,
        List<DuplicateGroup> duplicateGroups,
        CoverageMatrix coverageMatrix,
        List<UUID> createdTestCaseIds,
        List<String> warnings
) {
    public record DraftItem(
            String id,
            UUID sourceFragmentId,
            String sourceFragmentKey,
            String fragmentType,
            String sourcePath,
            String title,
            String description,
            String priority
    ) {
    }

    public record FullTestCaseDraft(
            String id,
            UUID sourceFragmentId,
            String sourceFragmentKey,
            String fragmentType,
            String sourcePath,
            String title,
            String description,
            String type,
            String priority,
            String preconditions,
            List<TestStep> steps,
            String expectedResult,
            Map<String, Object> testData,
            ReviewSummary review,
            String duplicateGroupId
    ) {
    }

    public record TestStep(
            Integer order,
            String action,
            String testData,
            String expectedResult
    ) {
    }

    public record ReviewSummary(
            String verdict,
            Double score,
            List<String> issues,
            List<String> recommendations
    ) {
    }

    public record DuplicateGroup(
            String id,
            String reason,
            Double similarity,
            List<String> testCaseIds
    ) {
    }

    public record CoverageMatrix(
            Integer sourceFragmentCount,
            Integer coveredFragmentCount,
            Integer uncoveredFragmentCount,
            Double coveragePercentage,
            List<CoverageRow> rows
    ) {
    }

    public record CoverageRow(
            UUID sourceFragmentId,
            String sourceFragmentKey,
            String fragmentType,
            String sourcePath,
            String reviewStatus,
            Boolean highRisk,
            Boolean covered,
            List<String> testCaseIds,
            List<String> gaps
    ) {
    }
}
