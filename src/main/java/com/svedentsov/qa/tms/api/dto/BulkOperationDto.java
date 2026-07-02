package com.svedentsov.qa.tms.api.dto;

import com.svedentsov.qa.tms.domain.integration.entity.TestCaseBulkOperation;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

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
            @NotNull(message = "Тип операции обязателен")
            TestCaseBulkOperation.OperationType operationType,
            @NotEmpty(message = "Список целевых ID не может быть пустым")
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
