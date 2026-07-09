package com.svedentsov.qa.orchestration.runtime.planning;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimePlannerRepairExceptionTest {

    @Test
    @SuppressWarnings("unchecked")
    void snapshotsNestedRepairDetailsBeforeCreatingObservation() {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("status", "before");
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("metadata", metadata);

        AgentRuntimePlannerRepairException exception =
                new AgentRuntimePlannerRepairException("Нужно исправить решение", details);
        metadata.put("status", "after");

        Map<String, Object> observationDetails = exception.observation().details();
        Map<String, Object> exportedMetadata = (Map<String, Object>) observationDetails.get("metadata");

        assertThat(observationDetails).containsEntry("repairable", true);
        assertThat(exportedMetadata).containsEntry("status", "before");
        assertThatThrownBy(() -> observationDetails.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedMetadata.put("status", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}

