package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.*;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeObservationTraceDetailsTest {

    @Test
    void exportsObservationTraceDetailsInStableOrder() {
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "CALL_RAG",
                AgentRuntimeObservation.Status.SUCCESS,
                "Найден ответ.",
                Map.of("sourceCount", 2),
                "tool",
                "CALL_RAG",
                "Ответ пользователю"
        );

        assertThat(AgentRuntimeObservationTraceDetails.from(observation).toMap())
                .containsExactly(
                        Map.entry("capabilityName", "CALL_RAG"),
                        Map.entry("status", "SUCCESS"),
                        Map.entry("summary", "Найден ответ."),
                        Map.entry("message", observation.messageLike()),
                        Map.entry("details", observation.details())
                );
    }

    @Test
    void keepsProviderToolMetadataInMessage() {
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "root-cause-analyzer",
                AgentRuntimeObservation.Status.SUCCESS,
                "RCA complete",
                Map.of("providerToolCallId", "call-1", "providerToolName", "CALL_AGENT")
        );

        Map<?, ?> message = (Map<?, ?>) AgentRuntimeObservationTraceDetails.from(observation).toMap().get("message");

        assertThat(message.get("tool_call_id")).isEqualTo("call-1");
        assertThat(message.get("providerToolName")).isEqualTo("CALL_AGENT");
    }

    @Test
    void redactsTraceDetailsBeforeExportingDirectObservationTraceDetails() {
        String secret = "TOKEN_SECRET_OBSERVATION_TRACE_20260630";

        Map<String, Object> traceDetails = new AgentRuntimeObservationTraceDetails(
                "CALL_RAG token=" + secret,
                "SUCCESS",
                "summary token=" + secret,
                Map.of(
                        "role", "tool",
                        "name", "CALL_RAG",
                        "content", "content token=" + secret,
                        "authorization", "Bearer " + secret
                ),
                Map.of(
                        "answer", "answer token=" + secret,
                        "safeMetricCount", 2
                )
        ).toMap();

        assertThat(traceDetails.toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(traceDetails.get("capabilityName").toString()).contains(AgentRuntimeRedactor.REDACTED);
        assertThat(traceDetails.get("summary").toString()).contains(AgentRuntimeRedactor.REDACTED);
        Map<?, ?> message = (Map<?, ?>) traceDetails.get("message");
        assertThat(message.get("content").toString()).contains(AgentRuntimeRedactor.REDACTED);
        assertThat(message.get("authorization")).isEqualTo(AgentRuntimeRedactor.REDACTED);
        Map<?, ?> details = (Map<?, ?>) traceDetails.get("details");
        assertThat(details.get("answer")).isEqualTo(AgentRuntimeRedactor.REDACTED);
        assertThat(details.get("safeMetricCount")).isEqualTo(2);
    }

    @Test
    @SuppressWarnings("unchecked")
    void snapshotsNestedMessageAndDetailsBeforeExportingDeepImmutableTraceMap() {
        Map<String, Object> messageMetadata = new LinkedHashMap<>();
        messageMetadata.put("status", "сообщение исходное");
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("role", "tool");
        message.put("metadata", messageMetadata);
        Map<String, Object> detailsMetadata = new LinkedHashMap<>();
        detailsMetadata.put("status", "детали исходные");
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("metadata", detailsMetadata);

        Map<String, Object> traceDetails = new AgentRuntimeObservationTraceDetails(
                "CALL_RAG",
                "SUCCESS",
                "Найден ответ.",
                message,
                details
        ).toMap();

        messageMetadata.put("status", "сообщение измененное");
        detailsMetadata.put("status", "детали измененные");
        Map<String, Object> exportedMessage = (Map<String, Object>) traceDetails.get("message");
        Map<String, Object> exportedMessageMetadata = (Map<String, Object>) exportedMessage.get("metadata");
        Map<String, Object> exportedDetails = (Map<String, Object>) traceDetails.get("details");
        Map<String, Object> exportedDetailsMetadata = (Map<String, Object>) exportedDetails.get("metadata");
        assertThat(exportedMessageMetadata).containsEntry("status", "сообщение исходное");
        assertThat(exportedDetailsMetadata).containsEntry("status", "детали исходные");
        assertThatThrownBy(() -> traceDetails.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedMessageMetadata.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedDetailsMetadata.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
