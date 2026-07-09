package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Типизированные метаданные безопасной ссылки на контекст.
 */
record AgentContextReferenceMetadata(Map<String, Object> values) {

    AgentContextReferenceMetadata {
        values = AgentRuntimeRedactor.redactNullableMap(AgentRuntimeImmutableMaps.copyNestedNullableValues(values));
    }

    static AgentContextReferenceMetadata sessionScoped() {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("sessionScoped", true);
        return new AgentContextReferenceMetadata(metadata);
    }

    static AgentContextReferenceMetadata explicitRequestId() {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("explicit", true);
        return new AgentContextReferenceMetadata(metadata);
    }

    static AgentContextReferenceMetadata openApiSource() {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("sourceKind", "openapi");
        return new AgentContextReferenceMetadata(metadata);
    }

    static AgentContextReferenceMetadata openApiInlineContent() {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("sourceKind", "openapi");
        metadata.put("rawContentIncluded", false);
        return new AgentContextReferenceMetadata(metadata);
    }

    static AgentContextReferenceMetadata inlineContext(int length) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("rawContentIncluded", false);
        metadata.put("length", length);
        return new AgentContextReferenceMetadata(metadata);
    }

    static AgentContextReferenceMetadata knowledgeSource(Object ordinal, Object docType, Object chunkId) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        putIfPresent(metadata, "ordinal", ordinal);
        putIfPresent(metadata, "docType", docType);
        putIfPresent(metadata, "chunkId", chunkId);
        return new AgentContextReferenceMetadata(metadata);
    }

    static AgentContextReferenceMetadata payloadKey(String payloadKey) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("payloadKey", Objects.requireNonNull(payloadKey, "Нужно указать ключ payload"));
        return new AgentContextReferenceMetadata(metadata);
    }

    static AgentContextReferenceMetadata requestTextLink(String sourceField, String linkType) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("sourceField", sourceField == null || sourceField.isBlank() ? "query" : sourceField);
        metadata.put("linkType", linkType == null || linkType.isBlank() ? "url" : linkType);
        metadata.put("rawContentIncluded", false);
        return new AgentContextReferenceMetadata(metadata);
    }

    Map<String, Object> toMap() {
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(values);
    }

    private static void putIfPresent(Map<String, Object> target, String key, Object value) {
        String text = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(value);
        if (text != null && !text.isBlank()) {
            target.put(key, value);
        }
    }
}
