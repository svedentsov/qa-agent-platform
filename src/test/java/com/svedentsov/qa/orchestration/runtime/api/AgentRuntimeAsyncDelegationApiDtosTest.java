package com.svedentsov.qa.orchestration.runtime.api;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeAsyncDelegationApiDtosTest {

    @Test
    void entrySnapshotsNestedMetadataBeforeExportingApiResponse() {
        Map<String, Object> nestedState = new LinkedHashMap<>();
        nestedState.put("status", "исходный");
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("runtimeState", nestedState);
        metadata.put("events", List.of(nestedState));

        AgentRuntimeAsyncDelegationApiDtos.Entry dto = new AgentRuntimeAsyncDelegationApiDtos.Entry(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                "qa-agent",
                "Проверить сценарий",
                "RUNNING",
                Instant.now(),
                Instant.now(),
                metadata,
                "",
                ""
        );

        nestedState.put("status", "измененный");

        @SuppressWarnings("unchecked")
        Map<String, Object> exportedState = (Map<String, Object>) dto.metadata().get("runtimeState");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> exportedEvents = (List<Map<String, Object>>) dto.metadata().get("events");

        assertThat(exportedState).containsEntry("status", "исходный");
        assertThat(exportedEvents.getFirst()).containsEntry("status", "исходный");
        assertThatThrownBy(() -> dto.metadata().put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedState.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedEvents.add(Map.of()))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedEvents.getFirst().put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
