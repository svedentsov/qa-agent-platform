package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentContextReferencePayloadViewTest {

    @Test
    void normalizesMapKeysAndReadsFirstNonBlankAlias() {
        Map<Object, Object> raw = new LinkedHashMap<>();
        raw.put(42, "answer");
        raw.put(null, "ignored");
        raw.put("sourceId", " ");
        raw.put("sourceUri", "  https://example.test/evidence  ");
        raw.put("metadata", Map.of(7, "line"));

        AgentContextReferencePayloadView view = AgentContextReferencePayloadView.from(raw);

        assertThat(view.value("42")).isEqualTo("answer");
        assertThat(view.values()).doesNotContainKey(null);
        assertThat(view.firstText("sourceId", "sourceUri")).isEqualTo("https://example.test/evidence");
        assertThat(view.mapValue("metadata")).containsEntry("7", "line");
        assertThatThrownBy(() -> view.values().put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void snapshotsNestedPayloadValuesAndExportsImmutableNestedMaps() {
        Map<Object, Object> nested = new LinkedHashMap<>();
        nested.put(7, "initial");
        Map<Object, Object> raw = new LinkedHashMap<>();
        raw.put("metadata", nested);

        AgentContextReferencePayloadView view = AgentContextReferencePayloadView.from(raw);
        nested.put(7, "mutated");

        @SuppressWarnings("unchecked")
        Map<String, Object> exportedMetadata = (Map<String, Object>) view.values().get("metadata");
        assertThat(exportedMetadata).containsEntry("7", "initial");
        assertThatThrownBy(() -> exportedMetadata.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void returnsEmptyViewForNonMapPayload() {
        AgentContextReferencePayloadView view = AgentContextReferencePayloadView.from("not-a-map");

        assertThat(view.isEmpty()).isTrue();
        assertThat(view.firstText("sourceId")).isNull();
        assertThat(view.firstText((String[]) null)).isNull();
        assertThat(view.mapValue("metadata")).isEmpty();
    }
}
