package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Типизированная модель агрегированных деталей трассы для набора контекстных ссылок.
 */
record AgentContextReferencesTraceDetails(
        List<AgentContextReferenceTraceDetails> references,
        int referenceCount,
        boolean rawContentIncluded,
        String referenceSetHash
) {

    AgentContextReferencesTraceDetails {
        references = List.copyOf(references == null ? List.of() : references);
        referenceCount = Math.max(0, referenceCount);
        rawContentIncluded = false;
        referenceSetHash = AgentRuntimeRedactor.redactText(referenceSetHash);
    }

    static AgentContextReferencesTraceDetails from(AgentContextReferences references) {
        return new AgentContextReferencesTraceDetails(
                references.references().stream()
                        .map(AgentContextReferenceTraceDetails::from)
                        .toList(),
                references.referenceCount(),
                references.rawContentIncluded(),
                references.referenceSetHash()
        );
    }

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("referenceCount", referenceCount);
        details.put("rawContentIncluded", false);
        details.put("referenceSetHash", referenceSetHash);
        details.put("references", references.stream()
                .map(AgentContextReferenceTraceDetails::toMap)
                .toList());
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }
}
