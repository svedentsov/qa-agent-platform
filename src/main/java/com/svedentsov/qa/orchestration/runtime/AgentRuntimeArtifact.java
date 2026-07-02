package com.svedentsov.qa.orchestration.runtime;

import java.time.Instant;
import java.util.Map;

/**
 * Короткий дескриптор артефакта агентской среды без хранения полного содержимого в трассе.
 *
 * <p>Запись хранит хеш, предпросмотр и метаданные, чтобы UI и траектория могли ссылаться
 * на результат возможности без повторной публикации больших или чувствительных данных.</p>
 */
public record AgentRuntimeArtifact(
        String artifactId,
        String kind,
        String contentHash,
        int originalLength,
        String preview,
        Instant createdAt,
        Map<String, Object> metadata
) {

    public AgentRuntimeArtifact {
        artifactId = artifactId == null ? "" : artifactId;
        kind = kind == null || kind.isBlank() ? "runtime-observation" : kind.trim();
        contentHash = contentHash == null ? "" : contentHash;
        originalLength = Math.max(0, originalLength);
        preview = preview == null ? "" : preview;
        createdAt = createdAt == null ? Instant.now() : createdAt;
        metadata = AgentRuntimeImmutableMaps.copyNestedNullableValues(metadata);
    }
}
