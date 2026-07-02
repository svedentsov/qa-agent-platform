package com.svedentsov.qa.orchestration.runtime;

import java.util.Map;

/**
 * Нормализованная запись использования одного обращения к адаптеру планировщика/провайдера.
 */
public record AgentRuntimeProviderUsage(
        long promptTokens,
        long completionTokens,
        String source
) {

    public AgentRuntimeProviderUsage {
        promptTokens = Math.max(0L, promptTokens);
        completionTokens = Math.max(0L, completionTokens);
        source = source == null || source.isBlank() ? "provider" : source.trim();
    }

    public long totalTokens() {
        return promptTokens + completionTokens;
    }

    public boolean known() {
        return totalTokens() > 0;
    }

    public Map<String, Object> traceSummary() {
        return AgentRuntimeProviderUsageTraceDetails.from(this).toMap();
    }
}
