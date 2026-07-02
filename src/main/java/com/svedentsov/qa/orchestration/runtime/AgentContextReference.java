package com.svedentsov.qa.orchestration.runtime;

import java.util.Map;

/**
 * Безопасная ссылка на источник контекста, использованный агентской средой.
 *
 * <p>Запись хранит идентификатор, тип, область владельца, URI источника, хеш/версию и решение безопасности,
 * но не хранит сырой контент. Он нужен для трассы, траектории и проверки свежести доказательств.</p>
 */
public record AgentContextReference(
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

    public AgentContextReference {
        referenceId = normalize(referenceId, "context-ref");
        type = type == null ? AgentContextReferenceType.INLINE_CONTEXT : type;
        ownerScope = normalize(ownerScope, "scope:anonymous");
        sourceId = normalize(sourceId, referenceId);
        sourceUri = normalize(sourceUri, type.name().toLowerCase() + ":" + sourceId);
        contentHash = normalize(contentHash, "");
        version = normalize(version, "request");
        retrievalMethod = normalize(retrievalMethod, "runtime-context");
        securityDecision = normalize(securityDecision, "ALLOWED");
        metadata = AgentRuntimeImmutableMaps.copyNestedNullableValues(metadata);
    }

    public Map<String, Object> toTraceDetails() {
        return AgentContextReferenceTraceDetails.from(this).toMap();
    }

    private static String normalize(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }
}
