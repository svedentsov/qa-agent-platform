package com.example.ragollama.scaffolding.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * DTO для результата выполнения компиляции.
 *
 * @param success        Флаг успеха.
 * @param compilerOutput Полный вывод процесса сборки (stdout + stderr).
 */
@Schema(description = "Результат выполнения компиляции")
public record CompilationResult(
        boolean success,
        String compilerOutput
) {
}
