package com.svedentsov.qa.orchestration.runtime.checkpoint;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeRecoverableCheckpointPayloadTest {

    @Test
    void readsRecoverableCheckpointFieldsFromJsonLikeDetails() {
        Map<Object, Object> details = new LinkedHashMap<>();
        details.put("recoverable", true);
        details.put("resumeAnswer", "  Ответ после восстановления  ");
        details.put("marker", "  E2E040  ");
        details.put("checkpointId", "  checkpoint-1  ");
        details.put(42, "numeric-key");
        details.put(null, "ignored");

        AgentRuntimeRecoverableCheckpointPayload payload = AgentRuntimeRecoverableCheckpointPayload.fromDetails(details);

        assertThat(payload.recoverable()).isTrue();
        assertThat(payload.answerOr("fallback")).isEqualTo("Ответ после восстановления");
        assertThat(payload.marker()).isEqualTo("E2E040");
        assertThat(payload.checkpointId()).isEqualTo("checkpoint-1");
        assertThat(payload.values())
                .containsEntry("42", "numeric-key")
                .doesNotContainKey(null);
    }

    @Test
    void keepsNullableLegacyValuesAndReturnsFallbacks() {
        Map<Object, Object> details = new LinkedHashMap<>();
        details.put("recoverable", true);
        details.put("resumeAnswer", null);
        details.put("marker", " ");
        details.put("checkpointId", null);

        AgentRuntimeRecoverableCheckpointPayload payload = AgentRuntimeRecoverableCheckpointPayload.fromDetails(details);

        assertThat(payload.answerOr("Восстановлено")).isEqualTo("Восстановлено");
        assertThat(payload.marker()).isEmpty();
        assertThat(payload.checkpointId()).isEmpty();
        assertThatThrownBy(() -> payload.values().put("marker", "changed"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void ignoresMalformedDetails() {
        AgentRuntimeRecoverableCheckpointPayload payload = AgentRuntimeRecoverableCheckpointPayload.fromDetails("not-a-map");

        assertThat(payload.recoverable()).isFalse();
        assertThat(payload.answerOr("fallback")).isEqualTo("fallback");
        assertThat(payload.marker()).isEmpty();
    }

    @Test
    @SuppressWarnings("unchecked")
    void snapshotsNestedDetailsAndExportsImmutableValues() {
        Map<Object, Object> metadata = new LinkedHashMap<>();
        metadata.put("status", "before");
        Map<Object, Object> details = new LinkedHashMap<>();
        details.put("recoverable", true);
        details.put("metadata", metadata);

        AgentRuntimeRecoverableCheckpointPayload payload = AgentRuntimeRecoverableCheckpointPayload.fromDetails(details);
        metadata.put("status", "after");

        Map<String, Object> exportedMetadata = (Map<String, Object>) payload.values().get("metadata");

        assertThat(exportedMetadata).containsEntry("status", "before");
        assertThatThrownBy(() -> payload.values().put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedMetadata.put("status", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
