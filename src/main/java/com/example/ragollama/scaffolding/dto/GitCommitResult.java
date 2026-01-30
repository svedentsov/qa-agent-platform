package com.example.ragollama.scaffolding.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Результат выполнения операции Git-коммита")
public record GitCommitResult(
        String branchName,
        String commitHash,
        List<String> committedFiles
) {
}
