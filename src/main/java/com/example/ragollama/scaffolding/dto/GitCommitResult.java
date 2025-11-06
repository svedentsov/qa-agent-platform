package com.example.ragollama.scaffolding.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * DTO для результата выполнения операции Git-коммита.
 *
 * @param branchName     Имя ветки, в которой был создан коммит.
 * @param commitHash     Полный SHA-хэш созданного коммита.
 * @param committedFiles Список файлов, включенных в коммит.
 */
@Schema(description = "Результат выполнения операции Git-коммита")
public record GitCommitResult(
        String branchName,
        String commitHash,
        List<String> committedFiles
) {
}
