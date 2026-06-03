package com.svedentsov.qa.knowledge.traceability.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * DTO для матрицы прослеживаемости между документами и тест-кейсами
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TraceabilityMatrixDto {

    /**
     * Список документов (строки матрицы)
     */
    private List<KnowledgePageRow> knowledgePages;

    /**
     * Список тест-кейсов (столбцы матрицы)
     */
    private List<TestCaseColumn> testCases;

    /**
     * Матрица связей: Map<knowledgePageId, Map<testCaseId, LinkInfo>>
     */
    private Map<UUID, Map<UUID, LinkInfo>> links;

    /**
     * Общая статистика
     */
    private MatrixStatistics statistics;

    /**
     * Информация о документе в строке матрицы
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class KnowledgePageRow {
        private UUID id;
        private String title;
        private String requirementType;
        private String requirementPriority;
        private Double classificationConfidence;
        private int linkedTestCasesCount;
        private double coveragePercentage;
        private LocalDateTime lastModified;
    }

    /**
     * Информация о тест-кейсе в столбце матрицы
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class TestCaseColumn {
        private UUID id;
        private String title;
        private String status;
        private String priority;
        private String projectId;
        private LocalDateTime lastModified;
    }

    /**
     * Информация о связи в ячейке матрицы
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class LinkInfo {
        private UUID relationId;
        private String relationType;
        private Float confidenceScore;
        private Boolean createdByAi;
        private LocalDateTime createdAt;
    }

    /**
     * Статистика матрицы
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class MatrixStatistics {
        private int totalKnowledgePages;
        private int totalTestCases;
        private int totalLinks;
        private double averageCoverage;
        private int pagesWithoutTests;
        private int orphanTests; // тесты без связей с документами
    }
}
