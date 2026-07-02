package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeProviderUsageTraceDetailsTest {

    @Test
    void exportsSingleProviderUsageToLegacyTraceMap() {
        AgentRuntimeProviderUsage usage = new AgentRuntimeProviderUsage(1_000L, 250L, " runtime-planner ");

        Map<String, Object> details = usage.traceSummary();

        assertThat(details)
                .containsEntry("source", "runtime-planner")
                .containsEntry("promptTokens", 1_000L)
                .containsEntry("completionTokens", 250L)
                .containsEntry("totalTokens", 1_250L)
                .containsEntry("known", true);
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void exportsLedgerWithCostsSourcesAndEntries() {
        AgentRuntimeProviderUsageLedger ledger = new AgentRuntimeProviderUsageLedger(List.of(
                new AgentRuntimeProviderUsage(1_000L, 250L, "runtime-planner"),
                new AgentRuntimeProviderUsage(2_000L, 50L, "runtime-planner"),
                new AgentRuntimeProviderUsage(0L, 0L, "provider-without-usage")
        ));

        Map<String, Object> details = ledger.traceSummary(2.0, 8.0);

        assertThat(details)
                .containsEntry("callCount", 3)
                .containsEntry("knownCallCount", 2)
                .containsEntry("known", true)
                .containsEntry("promptTokens", 3_000L)
                .containsEntry("completionTokens", 300L)
                .containsEntry("totalTokens", 3_300L)
                .containsEntry("inputCost", 6.0)
                .containsEntry("outputCost", 2.4)
                .containsEntry("totalCost", 8.4);
        assertThat((List<?>) details.get("entries")).hasSize(3);
        assertThat((List<?>) details.get("sources"))
                .anySatisfy(source -> {
                    Map<?, ?> sourceDetails = (Map<?, ?>) source;
                    assertThat(sourceDetails.get("source")).isEqualTo("runtime-planner");
                    assertThat(sourceDetails.get("callCount")).isEqualTo(2);
                    assertThat(sourceDetails.get("knownCallCount")).isEqualTo(2);
                    assertThat(sourceDetails.get("promptTokens")).isEqualTo(3_000L);
                    assertThat(sourceDetails.get("completionTokens")).isEqualTo(300L);
                });
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> list(details.get("entries")).add(Map.of()))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> list(details.get("sources")).add(Map.of()))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> map(list(details.get("sources")).get(0)).put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> map(list(details.get("entries")).get(0)).put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @SuppressWarnings("unchecked")
    private List<Object> list(Object value) {
        return (List<Object>) value;
    }

    @SuppressWarnings("unchecked")
    private Map<Object, Object> map(Object value) {
        return (Map<Object, Object>) value;
    }
}
