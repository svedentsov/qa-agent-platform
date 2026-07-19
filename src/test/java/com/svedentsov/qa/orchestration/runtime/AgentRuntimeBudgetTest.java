package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeBudgetTest {

    @Test
    void normalizesEveryUnsafeConstructorValue() {
        AgentRuntimeBudget budget = new AgentRuntimeBudget(
                -1,
                -2,
                -3,
                -4,
                -5,
                null,
                "  ",
                " eur ",
                -0.1,
                -0.2,
                -0.3
        );

        assertThat(budget.maxIterations()).isZero();
        assertThat(budget.maxCapabilityCalls()).isZero();
        assertThat(budget.maxDurationSeconds()).isZero();
        assertThat(budget.maxEstimatedTokens()).isZero();
        assertThat(budget.estimatedInputTokens()).isZero();
        assertThat(budget.costProvider()).isEqualTo("runtime-estimate");
        assertThat(budget.costModelName()).isEqualTo("runtime-estimate");
        assertThat(budget.costCurrency()).isEqualTo("EUR");
        assertThat(budget.inputCostPer1kTokens()).isZero();
        assertThat(budget.outputCostPer1kTokens()).isZero();
        assertThat(budget.maxEstimatedCost()).isZero();
    }

    @Test
    void trimsExplicitAccountingNamesAndUsesDefaultsInShortConstructor() {
        AgentRuntimeBudget explicit = new AgentRuntimeBudget(
                1, 2, 3, 4, 5,
                " provider ", " model ", " rub ",
                1.0, 2.0, 3.0
        );
        AgentRuntimeBudget defaults = new AgentRuntimeBudget(1, 2, 3, 4, 5);

        assertThat(explicit.costProvider()).isEqualTo("provider");
        assertThat(explicit.costModelName()).isEqualTo("model");
        assertThat(explicit.costCurrency()).isEqualTo("RUB");
        assertThat(defaults.costProvider()).isEqualTo("runtime-estimate");
        assertThat(defaults.costModelName()).isEqualTo("runtime-estimate");
        assertThat(defaults.costCurrency()).isEqualTo("USD");
    }

    @Test
    void tokenLimitIsDisabledOnlyByZeroAndExceededOnlyAboveLimit() {
        assertThat(new AgentRuntimeBudget(1, 1, 1, 0, 100).inputOverTokenBudget()).isFalse();
        assertThat(new AgentRuntimeBudget(1, 1, 1, 100, 100).inputOverTokenBudget()).isFalse();
        assertThat(new AgentRuntimeBudget(1, 1, 1, 100, 101).inputOverTokenBudget()).isTrue();
    }
}
