package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Типизированная модель деталей контекстной ссылки перед экспортом в детали трассы.
 */
record AgentContextReferenceTraceDetails(
        String referenceId,
        AgentContextReferenceType type,
        String ownerScope,
        String sourceId,
        String sourceUri,
        String contentHash,
        String version,
        String retrievalMethod,
        String securityDecision,
        Map<String, Object> metadata
) {

    AgentContextReferenceTraceDetails {
        referenceId = safe(referenceId, "context-ref");
        type = type == null ? AgentContextReferenceType.INLINE_CONTEXT : type;
        ownerScope = safe(ownerScope, "scope:anonymous");
        sourceId = safe(sourceId, referenceId);
        sourceUri = safe(sourceUri, type.name().toLowerCase() + ":" + sourceId);
        contentHash = safe(contentHash, "");
        version = safe(version, "request");
        retrievalMethod = safe(retrievalMethod, "runtime-context");
        securityDecision = safe(securityDecision, "ALLOWED");
        metadata = AgentRuntimeRedactor.redactNullableMap(AgentRuntimeImmutableMaps.copyNestedNullableValues(metadata));
    }

    static AgentContextReferenceTraceDetails from(AgentContextReference reference) {
        return new AgentContextReferenceTraceDetails(
                reference.referenceId(),
                reference.type(),
                reference.ownerScope(),
                reference.sourceId(),
                reference.sourceUri(),
                reference.contentHash(),
                reference.version(),
                reference.retrievalMethod(),
                reference.securityDecision(),
                reference.metadata()
        );
    }

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("referenceId", referenceId);
        details.put("type", type.name());
        details.put("ownerScope", ownerScope);
        details.put("sourceId", sourceId);
        details.put("sourceUri", sourceUri);
        details.put("contentHash", contentHash);
        details.put("version", version);
        details.put("retrievalMethod", retrievalMethod);
        details.put("securityDecision", securityDecision);
        details.put("metadata", metadata);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    private static String normalize(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private static String safe(String value, String fallback) {
        return AgentRuntimeRedactor.redactText(normalize(value, fallback));
    }
}
