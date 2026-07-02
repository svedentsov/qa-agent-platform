package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeObservationTest {

    @Test
    void unsupportedFactoryUsesTypedDetails() {
        AgentRuntimeObservation observation = AgentRuntimeObservation.unsupported(
                "CALL_RAG",
                "RAG не вернул быстрый ответ."
        );

        assertThat(observation.capabilityName()).isEqualTo("CALL_RAG");
        assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.UNSUPPORTED);
        assertThat(observation.details()).containsEntry("unsupported", true);
        Map<String, Object> details = AgentRuntimeUnsupportedObservationDetails.markUnsupported().toMap();

        assertThat(details)
                .containsEntry("unsupported", true);
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void messageLikeNormalizesProviderMetadataThroughRuntimeHelper() {
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "CALL_AGENT",
                AgentRuntimeObservation.Status.SUCCESS,
                "done",
                Map.of(
                        "providerToolCallId", new KeyAlias(" call-1 "),
                        "providerToolName", "   ",
                        "providerResponseId", 123,
                        "providerResponseItemId", " item-9 "
                )
        );

        assertThat(observation.messageLike())
                .containsEntry("tool_call_id", "call-1")
                .containsEntry("providerResponseId", "123")
                .containsEntry("providerResponseItemId", "item-9")
                .doesNotContainKey("providerToolName");
    }

    @Test
    void redactsCapabilityAndMessageFieldsAtObservationBoundary() {
        String secret = "TOKEN_SECRET_OBSERVATION_BOUNDARY_20260630";

        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "CALL_RAG token=" + secret,
                AgentRuntimeObservation.Status.SUCCESS,
                "summary token=" + secret,
                Map.of("answer", "answer token=" + secret),
                "tool token=" + secret,
                "CALL_RAG token=" + secret,
                "content token=" + secret
        );

        assertThat(observation.toString())
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain(secret);
        assertThat(observation.messageLike().toString())
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain(secret);
    }

    @Test
    @SuppressWarnings("unchecked")
    void snapshotsNestedDetailsAndExportsImmutableMessageMaps() {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("status", "before");
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("metadata", metadata);

        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "CALL_RAG",
                AgentRuntimeObservation.Status.SUCCESS,
                "done",
                details
        );
        metadata.put("status", "after");

        Map<String, Object> exportedMetadata = (Map<String, Object>) observation.details().get("metadata");
        Map<String, Object> message = observation.messageLike();

        assertThat(exportedMetadata).containsEntry("status", "before");
        assertThatThrownBy(() -> observation.details().put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedMetadata.put("status", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> message.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    private record KeyAlias(String key) {

        @Override
        public String toString() {
            return key;
        }
    }
}
