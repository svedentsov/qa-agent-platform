package com.svedentsov.qa.orchestration.runtime;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Типизированная модель трассы для накопленного расхода провайдера языковой модели.
 */
record AgentRuntimeProviderUsageLedgerTraceDetails(
        List<AgentRuntimeProviderUsageTraceDetails> entries,
        double inputCostPer1kTokens,
        double outputCostPer1kTokens
) {

    AgentRuntimeProviderUsageLedgerTraceDetails {
        entries = List.copyOf(entries == null ? List.of() : entries);
        inputCostPer1kTokens = Math.max(0.0, inputCostPer1kTokens);
        outputCostPer1kTokens = Math.max(0.0, outputCostPer1kTokens);
    }

    static AgentRuntimeProviderUsageLedgerTraceDetails from(
            AgentRuntimeProviderUsageLedger ledger,
            double inputCostPer1kTokens,
            double outputCostPer1kTokens
    ) {
        List<AgentRuntimeProviderUsageTraceDetails> details = ledger.entries().stream()
                .map(AgentRuntimeProviderUsageTraceDetails::from)
                .toList();
        return new AgentRuntimeProviderUsageLedgerTraceDetails(
                details,
                inputCostPer1kTokens,
                outputCostPer1kTokens
        );
    }

    Map<String, Object> toMap() {
        double inputCost = cost(promptTokens(), inputCostPer1kTokens);
        double outputCost = cost(completionTokens(), outputCostPer1kTokens);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("callCount", callCount());
        details.put("knownCallCount", knownCallCount());
        details.put("known", hasKnownUsage());
        details.put("promptTokens", promptTokens());
        details.put("completionTokens", completionTokens());
        details.put("totalTokens", totalTokens());
        details.put("inputCost", inputCost);
        details.put("outputCost", outputCost);
        details.put("totalCost", roundCost(inputCost + outputCost));
        details.put("sources", sourceSummaries());
        details.put("entries", entries.stream()
                .map(AgentRuntimeProviderUsageTraceDetails::toMap)
                .toList());
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    private int callCount() {
        return entries.size();
    }

    private int knownCallCount() {
        return (int) entries.stream()
                .filter(AgentRuntimeProviderUsageTraceDetails::known)
                .count();
    }

    private boolean hasKnownUsage() {
        return knownCallCount() > 0;
    }

    private long promptTokens() {
        return entries.stream()
                .mapToLong(AgentRuntimeProviderUsageTraceDetails::promptTokens)
                .sum();
    }

    private long completionTokens() {
        return entries.stream()
                .mapToLong(AgentRuntimeProviderUsageTraceDetails::completionTokens)
                .sum();
    }

    private long totalTokens() {
        return entries.stream()
                .mapToLong(AgentRuntimeProviderUsageTraceDetails::totalTokens)
                .sum();
    }

    private List<Map<String, Object>> sourceSummaries() {
        Map<String, SourceUsageTraceDetails> sources = new LinkedHashMap<>();
        for (AgentRuntimeProviderUsageTraceDetails entry : entries) {
            sources.computeIfAbsent(entry.source(), SourceUsageTraceDetails::new)
                    .record(entry);
        }
        List<Map<String, Object>> summaries = new ArrayList<>();
        for (SourceUsageTraceDetails source : sources.values()) {
            summaries.add(source.toMap());
        }
        return summaries;
    }

    private double cost(long tokens, double costPer1kTokens) {
        if (tokens <= 0L || costPer1kTokens <= 0.0) {
            return 0.0;
        }
        return roundCost((tokens / 1000.0) * costPer1kTokens);
    }

    private static double roundCost(double value) {
        return Math.round(value * 1_000_000.0) / 1_000_000.0;
    }

    /**
     * Описывает вложенный компонент Source Usage Trace Details, используемый в контуре agent runtime.
     */
    private static final class SourceUsageTraceDetails {

        private final String source;
        private int callCount;
        private int knownCallCount;
        private long promptTokens;
        private long completionTokens;

        private SourceUsageTraceDetails(String source) {
            this.source = source == null || source.isBlank() ? "unknown" : AgentRuntimeRedactor.redactText(source);
        }

        void record(AgentRuntimeProviderUsageTraceDetails usage) {
            callCount++;
            if (usage.known()) {
                knownCallCount++;
            }
            promptTokens += usage.promptTokens();
            completionTokens += usage.completionTokens();
        }

        Map<String, Object> toMap() {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("source", source);
            details.put("callCount", callCount);
            details.put("knownCallCount", knownCallCount);
            details.put("promptTokens", promptTokens);
            details.put("completionTokens", completionTokens);
            details.put("totalTokens", promptTokens + completionTokens);
            return AgentRuntimeImmutableMaps.copyNullableValues(details);
        }
    }
}
