package com.svedentsov.qa.orchestration.runtime.execution;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeUpdateProposalDetailsTest {

    @Test
    @SuppressWarnings("unchecked")
    void requestDetailsExportImmutableArgumentKeysList() {
        Map<String, Object> details = AgentRuntimeUpdateProposalDetails
                .request("MEMORY_PROPOSE", Map.of("summary", "Запомнить", "targetRef", "memory:user"))
                .toMap();

        assertThat(details)
                .containsEntry("decisionType", "MEMORY_PROPOSE")
                .containsEntry("payloadRedacted", true);
        assertThat(details.get("argumentKeys")).isEqualTo(java.util.List.of("summary", "targetRef"));
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> ((java.util.List<String>) details.get("argumentKeys")).add("later"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
