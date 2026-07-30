package com.svedentsov.qa.pushquality.application;

import java.util.Optional;
import java.util.UUID;

/**
 * Exact, project-partitioned storage boundary for validated semantic outputs.
 */
public interface PushSemanticCachePort {

    Optional<PushSemanticCacheEntry> find(
            UUID projectId,
            String evaluationFingerprint
    );

    CacheWriteResult putIfAbsent(PushSemanticCacheEntry entry);

    boolean evictIfSame(
            UUID projectId,
            String evaluationFingerprint,
            PushSemanticCacheEntry expectedEntry
    );

    enum CacheWriteResult {
        STORED,
        EXISTING_SAME_OUTPUT,
        CONFLICT
    }
}
