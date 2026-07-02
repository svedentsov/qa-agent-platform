package com.svedentsov.qa.orchestration.runtime.capability;

import java.util.Map;

/**
 * Маленькие операции сборки metadata для descriptor factories.
 */
final class AgentCapabilityMetadataSupport {

    private AgentCapabilityMetadataSupport() {
    }

    static void putIfPresent(Map<String, Object> metadata, String key, Object value) {
        if (value != null) {
            metadata.put(key, value);
        }
    }
}
