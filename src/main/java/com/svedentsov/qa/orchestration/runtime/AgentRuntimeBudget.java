package com.svedentsov.qa.orchestration.runtime;

import java.util.Map;

/**
 * Ограничения одного агентского цикла по итерациям, вызовам возможностей, времени, токенам и оценочной стоимости.
 *
 * <p>Record нормализует отрицательные значения в ноль и используется как защитное ограничение планировщика,
 * а не как источник биллинга: денежные поля являются локальной оценкой для трассы агентской среды.</p>
 */
public record AgentRuntimeBudget(
        int maxIterations,
        int maxCapabilityCalls,
        int maxDurationSeconds,
        int maxEstimatedTokens,
        int estimatedInputTokens,
        String costProvider,
        String costModelName,
        String costCurrency,
        double inputCostPer1kTokens,
        double outputCostPer1kTokens,
        double maxEstimatedCost
) {

    public AgentRuntimeBudget {
        maxIterations = Math.max(0, maxIterations);
        maxCapabilityCalls = Math.max(0, maxCapabilityCalls);
        maxDurationSeconds = Math.max(0, maxDurationSeconds);
        maxEstimatedTokens = Math.max(0, maxEstimatedTokens);
        estimatedInputTokens = Math.max(0, estimatedInputTokens);
        costProvider = normalize(costProvider, "runtime-estimate");
        costModelName = normalize(costModelName, "runtime-estimate");
        costCurrency = normalize(costCurrency, "USD").toUpperCase();
        inputCostPer1kTokens = Math.max(0.0, inputCostPer1kTokens);
        outputCostPer1kTokens = Math.max(0.0, outputCostPer1kTokens);
        maxEstimatedCost = Math.max(0.0, maxEstimatedCost);
    }

    public AgentRuntimeBudget(
            int maxIterations,
            int maxCapabilityCalls,
            int maxDurationSeconds,
            int maxEstimatedTokens,
            int estimatedInputTokens
    ) {
        this(
                maxIterations,
                maxCapabilityCalls,
                maxDurationSeconds,
                maxEstimatedTokens,
                estimatedInputTokens,
                "runtime-estimate",
                "runtime-estimate",
                "USD",
                0.0,
                0.0,
                0.0
        );
    }

    public boolean inputOverTokenBudget() {
        return maxEstimatedTokens > 0 && estimatedInputTokens > maxEstimatedTokens;
    }

    public Map<String, Object> traceSummary() {
        return usageSummary(0, 0, 0);
    }

    public Map<String, Object> usageSummary(int iteration, int capabilityCalls, int estimatedObservationTokens) {
        return usageSummary(iteration, capabilityCalls, estimatedObservationTokens, null);
    }

    public Map<String, Object> usageSummary(
            int iteration,
            int capabilityCalls,
            int estimatedObservationTokens,
            AgentRuntimeProviderUsage providerUsage
    ) {
        return usageSummary(
                iteration,
                capabilityCalls,
                estimatedObservationTokens,
                providerUsage,
                AgentRuntimeProviderUsageLedger.single(providerUsage)
        );
    }

    public Map<String, Object> usageSummary(
            int iteration,
            int capabilityCalls,
            int estimatedObservationTokens,
            AgentRuntimeProviderUsage providerUsage,
            AgentRuntimeProviderUsageLedger providerUsageLedger
    ) {
        return new AgentRuntimeBudgetTraceDetails(
                this,
                iteration,
                capabilityCalls,
                estimatedObservationTokens,
                providerUsage,
                providerUsageLedger
        ).toMap();
    }

    private static String normalize(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }
}
