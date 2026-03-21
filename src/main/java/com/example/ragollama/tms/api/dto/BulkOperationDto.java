package com.example.ragollama.tms.api.dto;

import com.example.ragollama.tms.domain.integration.entity.TestCaseBulkOperation;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * DTO для массовых операций над тест-кейсами.
 */
public final class BulkOperationDto {

    private BulkOperationDto() {
    }

    /**
     * Запрос на выполнение массовой операции.
     */
    public record BulkOperationRequest(
            TestCaseBulkOperation.OperationType operationType,
            List<UUID> targetIds,
            Map<String, Object> operationConfig
    ) {
    }

    /**
     * Ответ со статусом массовой операции.
     */
    public record BulkOperationResponse(
            UUID id,
            UUID projectId,
            String userId,
            TestCaseBulkOperation.OperationType operationType,
            int totalCount,
            int processedCount,
            int successCount,
            int errorCount,
            TestCaseBulkOperation.Status status,
            List<BulkOperationError> errors,
            OffsetDateTime createdAt,
            OffsetDateTime completedAt
    ) {
    }

    /**
     * Ошибка при выполнении массовой операции.
     */
    public record BulkOperationError(
            UUID testCaseId,
            String error
    ) {
    }
}