package com.example.ragollama.scaffolding.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * DTO для стандартизированного результата файловой операции.
 *
 * @param filePath     Относительный путь к файлу.
 * @param success      Флаг успеха операции.
 * @param message      Сообщение о результате.
 * @param bytesWritten Количество записанных байт (для операции записи).
 */
@Schema(description = "Результат выполнения файловой операции")
public record FileOperationResult(
        String filePath,
        boolean success,
        String message,
        Long bytesWritten
) {
}
