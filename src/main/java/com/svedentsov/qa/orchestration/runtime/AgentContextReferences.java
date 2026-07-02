package com.svedentsov.qa.orchestration.runtime;

import java.util.List;
import java.util.Map;

/**
 * Набор ссылок на контекст одного хода агентской среды.
 *
 * <p>{@code rawContentIncluded} принудительно нормализуется в {@code false}: наружные трасса и
 * траектория должны содержать ссылки и хеш набора, а не полный текст источников.</p>
 */
public record AgentContextReferences(
        List<AgentContextReference> references,
        int referenceCount,
        boolean rawContentIncluded,
        String referenceSetHash
) {

    public AgentContextReferences {
        references = List.copyOf(references == null ? List.of() : references);
        referenceCount = Math.max(0, referenceCount);
        rawContentIncluded = false;
        referenceSetHash = referenceSetHash == null ? "" : referenceSetHash.trim();
    }

    public static AgentContextReferences empty() {
        return new AgentContextReferences(List.of(), 0, false, "");
    }

    public Map<String, Object> toTraceDetails() {
        return AgentContextReferencesTraceDetails.from(this).toMap();
    }
}
