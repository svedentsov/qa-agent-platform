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
    Map<String, Object> metadata,
    String mediaType,
    String schemaVersion,
    String contentLocation,
    Instant expiresAt,
    AgentRuntimeArtifactResolutionStatus verificationStatus
) {

    public AgentRuntimeArtifact {
        artifactId = artifactId == null ? "" : artifactId;
        kind = kind == null || kind.isBlank() ? "runtime-observation" : kind.trim();
        contentHash = contentHash == null ? "" : contentHash;
        originalLength = Math.max(0, originalLength);
        preview = preview == null ? "" : preview;
        createdAt = createdAt == null ? Instant.now() : createdAt;
        metadata = AgentRuntimeImmutableMaps.copyNestedNullableValues(metadata);
        mediaType = mediaType == null || mediaType.isBlank() ? "text/plain; charset=UTF-8" : mediaType.trim();
        schemaVersion = schemaVersion == null || schemaVersion.isBlank() ? "runtime-artifact-v1" : schemaVersion.trim();
        contentLocation = contentLocation == null ? "" : contentLocation;
        expiresAt = expiresAt == null ? createdAt.plus(java.time.Duration.ofDays(30)) : expiresAt;
        verificationStatus = verificationStatus == null
                ? AgentRuntimeArtifactResolutionStatus.NOT_FOUND
                : verificationStatus;
    }

    public AgentRuntimeArtifact(
            String artifactId, String kind, String contentHash, int originalLength,
            String preview, Instant createdAt, Map<String, Object> metadata
    ) {
        this(artifactId, kind, contentHash, originalLength, preview, createdAt, metadata,
                "text/plain; charset=UTF-8", "runtime-artifact-v1", "",
                createdAt == null ? null : createdAt.plus(java.time.Duration.ofDays(30)),
                AgentRuntimeArtifactResolutionStatus.NOT_FOUND);
    }
}
