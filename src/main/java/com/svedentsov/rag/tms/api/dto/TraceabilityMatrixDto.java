package com.svedentsov.rag.tms.api.dto;

import java.util.List;
import java.util.UUID;

/**
 * DTO для представления матрицы трассировки требований.
 */
public record TraceabilityMatrixDto(
        UUID projectId,
        String projectName,
        int totalRequirements,
        int coveredRequirements,
        int uncoveredRequirements,
        double coveragePercentage,
        List<RequirementRow> requirements,
        List<TestCaseColumn> testCases,
        List<MatrixCell> cells,
        CoverageSummary summary
) {
    /**
     * Строка матрицы (требование).
     */
    public record RequirementRow(
            UUID id,
            String title,
            String type,
            String priority,
            String status,
            int linkedTestCases,
            double coverageScore
    ) {
    }

    /**
     * Столбец матрицы (тест-кейс).
     */
    public record TestCaseColumn(
            UUID id,
            String title,
            String type,
            boolean automated
    ) {
    }

    /**
     * Ячейка матрицы (связь).
     */
    public record MatrixCell(
            UUID requirementId,
            UUID testCaseId,
            String linkType,
            Float confidence,
            String linkedBy
    ) {
    }

    /**
     * Сводка покрытия.
     */
    public record CoverageSummary(
            int totalLinks,
            int aiGeneratedLinks,
            int manualLinks,
            int fullCoverageLinks,
            int partialCoverageLinks,
            int relatedLinks,
            double averageConfidence
    ) {
    }
}