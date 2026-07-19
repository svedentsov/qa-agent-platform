package com.svedentsov.qa.audit.export;

import reactor.core.publisher.Mono;

import java.io.OutputStream;
import java.time.Instant;
import java.util.UUID;

public interface AuditExportArtifactStore {

    Mono<StoredArtifact> write(UUID jobId, ArtifactWriter writer);

    Mono<byte[]> read(UUID jobId, String artifactRef);

    Mono<Void> delete(UUID jobId, String artifactRef);

    Mono<Long> cleanupPartialsBefore(Instant cutoff);

    @FunctionalInterface
    interface ArtifactWriter {
        ContentSummary write(OutputStream output) throws Exception;
    }

    record ContentSummary(int rowCount, long byteCount) {
    }

    record StoredArtifact(String artifactRef, String digest, int rowCount, long byteCount) {
    }
}
