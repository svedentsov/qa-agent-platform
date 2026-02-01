package com.example.ragollama.agent.knowledgegraph.model;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

@Schema(description = "Информация о последнем коммите")
public record LastCommitInfo(
        String commitHash,
        String authorName,
        String authorEmail,
        Instant commitTime,
        String commitMessage
) {
}
