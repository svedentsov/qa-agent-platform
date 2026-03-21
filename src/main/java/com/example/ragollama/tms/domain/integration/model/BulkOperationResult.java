package com.example.ragollama.tms.domain.integration.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.Map;

/**
 * Результат массовой операции над тест-кейсами.
 */
@Schema(description = "Результат массовой операции над тест-кейсами")
@JsonIgnoreProperties(ignoreUnknown = true)
public record BulkOperationResult(
        @Schema(description = "Тип операции")
        OperationType operationType,

        @Schema(description = "Общее количество обработанных тест-кейсов")
        int totalProcessed,

        @Schema(description = "Количество успешных операций")
        int successCount,

        @Schema(description = "Количество ошибок")
        int errorCount,

        @Schema(description = "Количество пропущенных (уже в целевом состоянии)")
        int skippedCount,

        @Schema(description = "Список ошибок")
        List<OperationError> errors,

        @Schema(description = "Дополнительные данные операции")
        Map<String, Object> metadata
) {
    public enum OperationType {
        STATUS_CHANGE,
        PRIORITY_CHANGE,
        TAG_ADD,
        TAG_REMOVE,
        ASSIGN,
        DELETE,
        EXPORT,
        DUPLICATE_DETECTION,
        MERGE_TAGS
    }

    public record OperationError(
            @Schema(description = "ID тест-кейса")
            String testCaseId,

            @Schema(description = "Код ошибки")
            String errorCode,

            @Schema(description = "Сообщение об ошибке")
            String message
    ) {
    }

    /**
     * Builder для удобного создания результата.
     */
    public static Builder builder(OperationType type) {
        return new Builder(type);
    }

    public static class Builder {
        private final OperationType operationType;
        private int totalProcessed;
        private int successCount;
        private int errorCount;
        private int skippedCount;
        private List<OperationError> errors = List.of();
        private Map<String, Object> metadata = Map.of();

        private Builder(OperationType type) {
            this.operationType = type;
        }

        public Builder totalProcessed(int count) {
            this.totalProcessed = count;
            return this;
        }

        public Builder successCount(int count) {
            this.successCount = count;
            return this;
        }

        public Builder errorCount(int count) {
            this.errorCount = count;
            return this;
        }

        public Builder skippedCount(int count) {
            this.skippedCount = count;
            return this;
        }

        public Builder errors(List<OperationError> errors) {
            this.errors = errors;
            return this;
        }

        public Builder metadata(Map<String, Object> metadata) {
            this.metadata = metadata;
            return this;
        }

        public BulkOperationResult build() {
            return new BulkOperationResult(
                    operationType,
                    totalProcessed,
                    successCount,
                    errorCount,
                    skippedCount,
                    errors,
                    metadata
            );
        }
    }
}
