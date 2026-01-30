package com.example.ragollama.scaffolding.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Результат выполнения файловой операции")
public record FileOperationResult(
        String filePath,
        boolean success,
        String message,
        Long bytesWritten
) {
}
