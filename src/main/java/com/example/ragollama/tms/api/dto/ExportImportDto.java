package com.example.ragollama.tms.api.dto;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * DTO для экспорта и импорта тест-кейсов.
 */
public final class ExportImportDto {

    private ExportImportDto() {
    }

    // ==================== Export ====================

    /**
     * Запрос на экспорт тест-кейсов.
     */
    public record ExportRequest(
            ExportType exportType,
            List<UUID> testCaseIds,
            Map<String, Object> filterConfig,
            boolean includeHistory,
            boolean includeMetrics
    ) {
    }

    /**
     * Ответ после запроса экспорта.
     */
    public record ExportResponse(
            UUID exportId,
            ExportType exportType,
            int totalCount,
            String status,
            String downloadUrl,
            OffsetDateTime createdAt
    ) {
    }

    public enum ExportType {
        EXCEL, CSV, JSON, XML, PDF
    }

    // ==================== Import ====================

    /**
     * Запрос на импорт тест-кейсов.
     */
    public record ImportRequest(
            ImportType importType,
            String fileName,
            String fileContent,
            boolean skipDuplicates,
            boolean updateExisting
    ) {
    }

    /**
     * Ответ после импорта.
     */
    public record ImportResponse(
            UUID importId,
            ImportType importType,
            int totalCount,
            int importedCount,
            int skippedCount,
            int errorCount,
            String status,
            List<ImportError> errors,
            OffsetDateTime createdAt
    ) {
    }

    public record ImportError(
            int row,
            String field,
            String error
    ) {
    }

    public enum ImportType {
        EXCEL, CSV, JSON, XML
    }
}