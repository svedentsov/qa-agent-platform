package com.svedentsov.qa.assistant.contract;

import java.util.UUID;

/** Optional retrieval controls for one assistant request. */
public record AssistantRagOptions(UUID projectId, Integer topK, Double similarityThreshold) {
}
