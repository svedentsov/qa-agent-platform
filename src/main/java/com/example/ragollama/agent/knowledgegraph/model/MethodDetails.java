package com.example.ragollama.agent.knowledgegraph.model;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Детальная информация о методе и его истории изменений")
public record MethodDetails(
        String methodName,
        int startLine,
        int endLine,
        LastCommitInfo lastCommitInfo
) {
}
