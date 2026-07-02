package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Детали раннего резервного сценария, когда запрос превышает оценочный токен-бюджет агентской среды.
 */
final record AgentRuntimeBudgetFallbackDetails(
        boolean budgetExhausted,
        boolean tokenBudgetExceeded,
        AgentRuntimeBudget budget
) {

    static AgentRuntimeBudgetFallbackDetails exceeded(AgentRuntimeBudget budget) {
        return new AgentRuntimeBudgetFallbackDetails(true, true, budget);
    }

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("budgetExhausted", budgetExhausted);
        details.put("tokenBudgetExceeded", tokenBudgetExceeded);
        if (budget != null) {
            details.put("budget", budget.traceSummary());
        }
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }
}
