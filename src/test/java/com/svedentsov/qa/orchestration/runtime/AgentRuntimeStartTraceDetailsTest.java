package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeStartTraceDetailsTest {

    @Test
    @SuppressWarnings("unchecked")
    void snapshotsNestedTraceSectionsAndExportsImmutableDetails() {
        Map<String, Object> toolsetMetadata = new LinkedHashMap<>();
        toolsetMetadata.put("fingerprint", "before");
        Map<String, Object> toolsetSnapshot = new LinkedHashMap<>();
        toolsetSnapshot.put("metadata", toolsetMetadata);
        Map<String, Object> budgetMetadata = new LinkedHashMap<>();
        budgetMetadata.put("state", "before");
        Map<String, Object> runtimeBudget = new LinkedHashMap<>();
        runtimeBudget.put("metadata", budgetMetadata);

        AgentRuntimeStartTraceDetails details = new AgentRuntimeStartTraceDetails(
                "task-1",
                1,
                "AGENT",
                "fingerprint-1",
                toolsetSnapshot,
                2,
                1,
                null,
                null,
                runtimeBudget,
                null,
                null
        );
        toolsetMetadata.put("fingerprint", "after");
        budgetMetadata.put("state", "after");

        Map<String, Object> exported = details.toMap();
        Map<String, Object> exportedToolset = (Map<String, Object>) exported.get("toolsetSnapshot");
        Map<String, Object> exportedToolsetMetadata = (Map<String, Object>) exportedToolset.get("metadata");
        Map<String, Object> exportedBudget = (Map<String, Object>) exported.get("runtimeBudget");
        Map<String, Object> exportedBudgetMetadata = (Map<String, Object>) exportedBudget.get("metadata");

        assertThat(exportedToolsetMetadata).containsEntry("fingerprint", "before");
        assertThat(exportedBudgetMetadata).containsEntry("state", "before");
        assertThatThrownBy(() -> exported.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedToolsetMetadata.put("fingerprint", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedBudgetMetadata.put("state", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
