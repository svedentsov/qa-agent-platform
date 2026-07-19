package com.svedentsov.qa.orchestration.runtime.planning;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimePromptObservationViewTest {

    @Test
    void fromKeepsPlannerMessageLikeSnapshotWithoutRawDetails() {
        UUID evidenceId = UUID.randomUUID();
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "CALL_RAG",
                AgentRuntimeObservation.Status.SUCCESS,
                "Найден ответ",
                Map.of(
                        "providerToolCallId", "tool-call-1",
                        "rawPayload", "SECRET_RAW_PAYLOAD",
                        "committedEvidenceIds", List.of(evidenceId.toString())
                ),
                "tool",
                "rag",
                "Полный текст для UI",
                "Короткое сообщение для planner"
        );

        AgentRuntimePromptObservationView view = AgentRuntimePromptObservationView.from(observation);

        assertThat(view.capabilityName()).isEqualTo("CALL_RAG");
        assertThat(view.status()).isEqualTo("SUCCESS");
        assertThat(view.summary()).isEqualTo("Найден ответ");
        assertThat(view.message())
                .containsEntry("role", "tool")
                .containsEntry("name", "rag")
                .containsEntry("content", "Короткое сообщение для planner")
                .containsEntry("tool_call_id", "tool-call-1")
                .doesNotContainKeys("rawPayload");
        assertThat(view.committedEvidenceIds()).containsExactly(evidenceId.toString());
        assertThat(view.toString()).doesNotContain("SECRET_RAW_PAYLOAD");
    }

    @Test
    @SuppressWarnings("unchecked")
    void snapshotsNestedMessageAndKeepsExportDeepImmutable() {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("source", "before");
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("metadata", metadata);

        AgentRuntimePromptObservationView view = new AgentRuntimePromptObservationView(
                "CALL_RAG",
                "SUCCESS",
                "Найдено",
                message
        );
        metadata.put("source", "after");

        Map<String, Object> exported = view.message();
        Map<String, Object> exportedMetadata = (Map<String, Object>) exported.get("metadata");

        assertThat(exportedMetadata).containsEntry("source", "before");
        assertThatThrownBy(() -> exported.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedMetadata.put("source", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
