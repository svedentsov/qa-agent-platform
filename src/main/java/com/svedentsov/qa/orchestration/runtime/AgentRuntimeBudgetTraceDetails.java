package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Типизированная модель трассы для лимитов, оценки токенов и фактического расхода провайдера.
 */
record AgentRuntimeBudgetTraceDetails(
        AgentRuntimeBudget budget,
        int iteration,
        int capabilityCalls,
        int estimatedObservationTokens,
        AgentRuntimeProviderUsage providerUsage,
        AgentRuntimeProviderUsageLedger providerUsageLedger
) {

    AgentRuntimeBudgetTraceDetails {
        budget = Objects.requireNonNull(budget, "Нужно передать бюджет агентского режима");
        iteration = Math.max(0, iteration);
        capabilityCalls = Math.max(0, capabilityCalls);
        estimatedObservationTokens = Math.max(0, estimatedObservationTokens);
        providerUsageLedger = providerUsageLedger == null
                ? AgentRuntimeProviderUsageLedger.empty()
                : providerUsageLedger;
    }

    Map<String, Object> toMap() {
        int estimatedTotalTokens = budget.estimatedInputTokens() + estimatedObservationTokens;
        double estimatedInputCost = cost(budget.estimatedInputTokens(), budget.inputCostPer1kTokens());
        double estimatedObservationCost = cost(estimatedObservationTokens, budget.inputCostPer1kTokens());
        double estimatedTotalCost = roundCost(estimatedInputCost + estimatedObservationCost);
        boolean actualUsageKnown = providerUsage != null && providerUsage.known();
        long actualPromptTokens = providerUsage == null ? 0L : providerUsage.promptTokens();
        long actualCompletionTokens = providerUsage == null ? 0L : providerUsage.completionTokens();
        long actualTotalTokens = providerUsage == null ? 0L : providerUsage.totalTokens();
        double actualInputCost = cost(actualPromptTokens, budget.inputCostPer1kTokens());
        double actualOutputCost = cost(actualCompletionTokens, budget.outputCostPer1kTokens());
        double actualTotalCost = roundCost(actualInputCost + actualOutputCost);
        double cumulativeActualInputCost = cost(providerUsageLedger.promptTokens(), budget.inputCostPer1kTokens());
        double cumulativeActualOutputCost = cost(providerUsageLedger.completionTokens(), budget.outputCostPer1kTokens());
        double cumulativeActualTotalCost = roundCost(cumulativeActualInputCost + cumulativeActualOutputCost);
        boolean pricingConfigured = budget.inputCostPer1kTokens() > 0.0
                || budget.outputCostPer1kTokens() > 0.0
                || budget.maxEstimatedCost() > 0.0;

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("maxIterations", budget.maxIterations());
        details.put("iteration", iteration);
        details.put("remainingIterations", Math.max(0, budget.maxIterations() - iteration));
        details.put("maxCapabilityCalls", budget.maxCapabilityCalls());
        details.put("capabilityCalls", capabilityCalls);
        details.put("remainingCapabilityCalls", Math.max(0, budget.maxCapabilityCalls() - capabilityCalls));
        details.put("maxDurationSeconds", budget.maxDurationSeconds());
        details.put("maxEstimatedTokens", budget.maxEstimatedTokens());
        details.put("estimatedInputTokens", budget.estimatedInputTokens());
        details.put("estimatedObservationTokens", estimatedObservationTokens);
        details.put("estimatedTotalTokens", estimatedTotalTokens);
        details.put("estimatedCostUnits", costUnits(estimatedTotalTokens));
        details.put("maxCostUnits", budget.maxEstimatedTokens() > 0 ? costUnits(budget.maxEstimatedTokens()) : 0);
        details.put("tokenBudgetExceeded", budget.maxEstimatedTokens() > 0
                && estimatedTotalTokens > budget.maxEstimatedTokens());
        details.put("costCurrency", safeText(budget.costCurrency()));
        details.put("costProvider", safeText(budget.costProvider()));
        details.put("costModelName", safeText(budget.costModelName()));
        details.put("pricingConfigured", pricingConfigured);
        details.put("pricingSource", pricingConfigured ? "app.agent-workflow" : "not_configured");
        details.put("inputCostPer1kTokens", budget.inputCostPer1kTokens());
        details.put("outputCostPer1kTokens", budget.outputCostPer1kTokens());
        details.put("estimatedInputCost", estimatedInputCost);
        details.put("estimatedObservationCost", estimatedObservationCost);
        details.put("estimatedOutputCost", actualOutputCost);
        details.put("estimatedOutputCostKnown", actualUsageKnown && actualCompletionTokens > 0L);
        details.put("estimatedTotalCost", estimatedTotalCost);
        details.put("actualProviderUsageKnown", actualUsageKnown);
        details.put("actualProviderUsageSource", safeText(providerUsage == null ? "" : providerUsage.source()));
        details.put("actualPromptTokens", actualPromptTokens);
        details.put("actualCompletionTokens", actualCompletionTokens);
        details.put("actualTotalTokens", actualTotalTokens);
        details.put("actualInputCost", actualInputCost);
        details.put("actualOutputCost", actualOutputCost);
        details.put("actualTotalCost", actualTotalCost);
        details.put("providerUsageLedger", providerUsageLedger.traceSummary(
                budget.inputCostPer1kTokens(),
                budget.outputCostPer1kTokens()
        ));
        details.put("cumulativeActualProviderUsageKnown", providerUsageLedger.hasKnownUsage());
        details.put("cumulativeActualProviderUsageCallCount", providerUsageLedger.callCount());
        details.put("cumulativeActualProviderUsageKnownCallCount", providerUsageLedger.knownCallCount());
        details.put("cumulativeActualPromptTokens", providerUsageLedger.promptTokens());
        details.put("cumulativeActualCompletionTokens", providerUsageLedger.completionTokens());
        details.put("cumulativeActualTotalTokens", providerUsageLedger.totalTokens());
        details.put("cumulativeActualInputCost", cumulativeActualInputCost);
        details.put("cumulativeActualOutputCost", cumulativeActualOutputCost);
        details.put("cumulativeActualTotalCost", cumulativeActualTotalCost);
        details.put("maxEstimatedCost", budget.maxEstimatedCost());
        details.put("costBudgetExceeded", budget.maxEstimatedCost() > 0.0
                && (providerUsageLedger.hasKnownUsage()
                ? cumulativeActualTotalCost
                : (actualUsageKnown ? actualTotalCost : estimatedTotalCost)) > budget.maxEstimatedCost());
        details.put("costAccounting", pricingConfigured
                ? (actualUsageKnown
                ? "provider_usage_token_pricing"
                : "configured_input_side_token_pricing")
                : "rough_tokens_per_1k_without_pricing");
        details.put("cumulativeCostAccounting", pricingConfigured
                ? (providerUsageLedger.hasKnownUsage()
                ? "provider_usage_ledger_token_pricing"
                : "configured_input_side_token_pricing")
                : "rough_tokens_per_1k_without_pricing");
        details.put("costUnitAccounting", "rough_tokens_per_1k");
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    private String safeText(String value) {
        return value == null ? "" : AgentRuntimeRedactor.redactText(value);
    }

    private int costUnits(int tokens) {
        if (tokens <= 0) {
            return 0;
        }
        return Math.max(1, (int) Math.ceil(tokens / 1000.0));
    }

    private double cost(int tokens, double costPer1kTokens) {
        if (tokens <= 0 || costPer1kTokens <= 0.0) {
            return 0.0;
        }
        return roundCost((tokens / 1000.0) * costPer1kTokens);
    }

    private double cost(long tokens, double costPer1kTokens) {
        if (tokens <= 0L || costPer1kTokens <= 0.0) {
            return 0.0;
        }
        return roundCost((tokens / 1000.0) * costPer1kTokens);
    }

    private double roundCost(double value) {
        return Math.round(value * 1_000_000.0) / 1_000_000.0;
    }
}
