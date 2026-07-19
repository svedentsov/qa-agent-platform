package com.svedentsov.qa.assistant.contract;

/** Optional retrieval controls for one assistant request. */
public record AssistantRagOptions(Integer topK, Double similarityThreshold) {
}
