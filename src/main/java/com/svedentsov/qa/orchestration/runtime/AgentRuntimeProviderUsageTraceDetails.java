package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Типизированная модель трассы для одного вызова провайдера языковой модели.
 */
record AgentRuntimeProviderUsageTraceDetails(
        String source,
        long promptTokens,
        long completionTokens
) {

    AgentRuntimeProviderUsageTraceDetails {
        source = source == null || source.isBlank() ? "provider" : AgentRuntimeRedactor.redactText(source);
        promptTokens = Math.max(0L, promptTokens);
        completionTokens = Math.max(0L, completionTokens);
    }

    static AgentRuntimeProviderUsageTraceDetails from(AgentRuntimeProviderUsage usage) {
        return new AgentRuntimeProviderUsageTraceDetails(
                usage.source(),
                usage.promptTokens(),
                usage.completionTokens()
        );
    }

    long totalTokens() {
        return promptTokens + completionTokens;
    }

    boolean known() {
        return totalTokens() > 0L;
    }

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("source", source);
        details.put("promptTokens", promptTokens);
        details.put("completionTokens", completionTokens);
        details.put("totalTokens", totalTokens());
        details.put("known", known());
        return AgentRuntimeImmutableMaps.copyNullableValues(details);
    }
}
