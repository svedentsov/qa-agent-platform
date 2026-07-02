package com.svedentsov.qa.orchestration.runtime;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Локальное хранилище артефактов агентской среды в памяти текущего процесса.
 *
 * <p>Хранилище намеренно возвращает только {@link AgentRuntimeArtifact}: полное содержимое
 * не публикуется наружу, а в трассу попадают хеш, предпросмотр и метаданные. Политика долговременного
 * хранения и удержания для таких артефактов должна вводиться отдельным срезом сохранения.</p>
 */
@Component
public class AgentRuntimeArtifactStore {

    private final ConcurrentMap<String, AgentRuntimeArtifact> artifacts = new ConcurrentHashMap<>();

    public AgentRuntimeArtifact store(String kind, String content, String preview, Map<String, Object> metadata) {
        String safeContent = content == null ? "" : content;
        String artifactId = "runtime-artifact-" + UUID.randomUUID();
        AgentRuntimeArtifact artifact = new AgentRuntimeArtifact(
                artifactId,
                kind,
                sha256(safeContent),
                safeContent.length(),
                preview == null ? "" : preview,
                Instant.now(),
                metadata
        );
        artifacts.put(artifactId, artifact);
        return artifact;
    }

    public AgentRuntimeArtifact find(String artifactId) {
        return artifactId == null ? null : artifacts.get(artifactId);
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(digest.length * 2);
            for (byte item : digest) {
                result.append(String.format("%02x", item));
            }
            return result.toString();
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 недоступен", error);
        }
    }
}
