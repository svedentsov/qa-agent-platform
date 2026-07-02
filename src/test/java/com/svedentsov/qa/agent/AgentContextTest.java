package com.svedentsov.qa.agent;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentContextTest {

    @Test
    @SuppressWarnings("unchecked")
    void snapshotsPayloadDeeplyAndReturnsImmutablePayload() {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("status", "before");
        metadata.put("steps", new ArrayList<>(List.of("planned")));
        List<Object> items = new ArrayList<>(List.of(metadata));
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("metadata", metadata);
        payload.put("items", items);
        payload.put("nullable", null);

        AgentContext context = new AgentContext(UUID.randomUUID(), "trace-context", payload);

        metadata.put("status", "after");
        ((List<String>) metadata.get("steps")).add("mutated");
        items.add(Map.of("late", true));
        payload.put("late", "mutation");

        Map<String, Object> copiedMetadata = (Map<String, Object>) context.payload().get("metadata");
        List<String> copiedSteps = (List<String>) copiedMetadata.get("steps");
        List<Object> copiedItems = (List<Object>) context.payload().get("items");

        assertThat(context.payload())
                .containsEntry("nullable", null)
                .doesNotContainKey("late");
        assertThat(copiedMetadata).containsEntry("status", "before");
        assertThat(copiedSteps).containsExactly("planned");
        assertThat(copiedItems).hasSize(1);

        assertThatThrownBy(() -> context.payload().put("late", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> copiedMetadata.put("status", "late"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> copiedSteps.add("late"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> copiedItems.add("late"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void builderBuildsImmutablePayloadSnapshot() {
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("value", "before");
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("nested", nested);
        AgentContext.Builder builder = AgentContext.builder()
                .payload(payload)
                .input("query", "проверить контекст");

        AgentContext context = builder.build();

        nested.put("value", "after");
        payload.put("late", "mutation");
        builder.input("builderLate", "mutation");

        Map<String, Object> copiedNested = (Map<String, Object>) context.payload().get("nested");

        assertThat(context.payload())
                .containsEntry("query", "проверить контекст")
                .doesNotContainKeys("late", "builderLate");
        assertThat(copiedNested).containsEntry("value", "before");
        assertThat(context.withSessionId(UUID.randomUUID()).withTraceId("new-trace").payload())
                .containsEntry("query", "проверить контекст")
                .doesNotContainKeys("late", "builderLate");
    }
}
