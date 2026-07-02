package com.svedentsov.qa.orchestration.runtime;

import java.util.List;
import java.util.Map;

/**
 * Накопитель использования по всем обращениям к провайдеру/планировщику внутри одного цикла агентской среды.
 *
 * <p>Накопитель отделяет стоимость и сводку токенов от самих решений планировщика, чтобы
 * бюджетную трассу можно было строить единообразно даже при резервном сценарии или нулевых данных использования.</p>
 */
public record AgentRuntimeProviderUsageLedger(List<AgentRuntimeProviderUsage> entries) {

    public AgentRuntimeProviderUsageLedger {
        entries = entries == null
                ? List.of()
                : entries.stream()
                .filter(entry -> entry != null)
                .toList();
    }

    public static AgentRuntimeProviderUsageLedger empty() {
        return new AgentRuntimeProviderUsageLedger(List.of());
    }

    public static AgentRuntimeProviderUsageLedger single(AgentRuntimeProviderUsage usage) {
        return usage == null
                ? empty()
                : new AgentRuntimeProviderUsageLedger(List.of(usage));
    }

    public boolean hasEntries() {
        return !entries.isEmpty();
    }

    public int callCount() {
        return entries.size();
    }

    public int knownCallCount() {
        return (int) entries.stream()
                .filter(AgentRuntimeProviderUsage::known)
                .count();
    }

    public boolean hasKnownUsage() {
        return knownCallCount() > 0;
    }

    public long promptTokens() {
        return entries.stream()
                .mapToLong(AgentRuntimeProviderUsage::promptTokens)
                .sum();
    }

    public long completionTokens() {
        return entries.stream()
                .mapToLong(AgentRuntimeProviderUsage::completionTokens)
                .sum();
    }

    public long totalTokens() {
        return entries.stream()
                .mapToLong(AgentRuntimeProviderUsage::totalTokens)
                .sum();
    }

    public Map<String, Object> traceSummary(double inputCostPer1kTokens, double outputCostPer1kTokens) {
        return AgentRuntimeProviderUsageLedgerTraceDetails.from(
                this,
                inputCostPer1kTokens,
                outputCostPer1kTokens
        ).toMap();
    }
}
