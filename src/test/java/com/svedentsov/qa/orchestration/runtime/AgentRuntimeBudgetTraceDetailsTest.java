package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeBudgetTraceDetailsTest {

    @Test
    void exportsBudgetUsageWithProviderLedgerToLegacyTraceMap() {
        AgentRuntimeBudget budget = new AgentRuntimeBudget(
                5,
                10,
                60,
                2_500,
                1_200,
                "openai",
                "gpt-test",
                "usd",
                2.0,
                8.0,
                5.0
        );
        AgentRuntimeProviderUsage currentUsage = new AgentRuntimeProviderUsage(1_000L, 250L, "runtime-planner");
        AgentRuntimeProviderUsageLedger ledger = new AgentRuntimeProviderUsageLedger(List.of(
                currentUsage,
                new AgentRuntimeProviderUsage(2_000L, 50L, "planner-final")
        ));

        Map<String, Object> details = budget.usageSummary(2, 3, 400, currentUsage, ledger);

        assertThat(details)
                .containsEntry("maxIterations", 5)
                .containsEntry("iteration", 2)
                .containsEntry("remainingIterations", 3)
                .containsEntry("maxCapabilityCalls", 10)
                .containsEntry("capabilityCalls", 3)
                .containsEntry("remainingCapabilityCalls", 7)
                .containsEntry("estimatedTotalTokens", 1_600)
                .containsEntry("actualProviderUsageKnown", true)
                .containsEntry("actualPromptTokens", 1_000L)
                .containsEntry("actualCompletionTokens", 250L)
                .containsEntry("actualTotalCost", 4.0)
                .containsEntry("cumulativeActualPromptTokens", 3_000L)
                .containsEntry("cumulativeActualCompletionTokens", 300L)
                .containsEntry("cumulativeActualTotalCost", 8.4)
                .containsEntry("costBudgetExceeded", true)
                .containsEntry("costAccounting", "provider_usage_token_pricing")
                .containsEntry("cumulativeCostAccounting", "provider_usage_ledger_token_pricing");
        Map<?, ?> providerUsageLedger = (Map<?, ?>) details.get("providerUsageLedger");
        assertThat(providerUsageLedger.get("totalCost")).isEqualTo(8.4);
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> mutable(providerUsageLedger).put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void redactsBudgetAndProviderUsageTraceText() {
        String secret = "TOKEN_SECRET_BUDGET_TRACE_20260630";
        AgentRuntimeBudget budget = new AgentRuntimeBudget(
                5,
                10,
                60,
                2_500,
                1_200,
                "provider token=" + secret,
                "model-" + secret,
                "usd token=" + secret,
                2.0,
                8.0,
                5.0
        );
        AgentRuntimeProviderUsage currentUsage = new AgentRuntimeProviderUsage(1_000L, 250L, "runtime token=" + secret);
        AgentRuntimeProviderUsageLedger ledger = new AgentRuntimeProviderUsageLedger(List.of(
                currentUsage,
                new AgentRuntimeProviderUsage(2_000L, 50L, "repair-" + secret)
        ));

        Map<String, Object> details = budget.usageSummary(2, 3, 400, currentUsage, ledger);

        assertThat(details)
                .containsEntry("estimatedTotalTokens", 1_600)
                .containsEntry("actualPromptTokens", 1_000L)
                .containsEntry("cumulativeActualPromptTokens", 3_000L);
        assertThat(details.toString())
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain(secret);
    }

    @SuppressWarnings("unchecked")
    private Map<Object, Object> mutable(Map<?, ?> value) {
        return (Map<Object, Object>) value;
    }
}
