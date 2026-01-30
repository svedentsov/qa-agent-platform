package com.example.ragollama.scaffolding.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Результат выполнения компиляции")
public record CompilationResult(
        boolean success,
        String compilerOutput
) {
}
