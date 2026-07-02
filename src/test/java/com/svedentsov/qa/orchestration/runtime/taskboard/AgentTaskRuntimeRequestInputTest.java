package com.svedentsov.qa.orchestration.runtime.taskboard;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentTaskRuntimeRequestInputTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void normalizesPayloadAliasesIntoRuntimeRequest() {
        UUID sessionId = UUID.randomUUID();
        UUID fileId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        AgentTask task = task(UUID.randomUUID(), "root-cause-analyzer");
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("task", "  Разбери падение checkout-тестов  ");
        payload.put("context", "Логи запуска #42");
        payload.put("model", "  qa-local  ");
        payload.put("sessionId", sessionId.toString());
        payload.put("ragOptions", Map.of("topK", "7", "similarityThreshold", "0.62"));
        payload.put("fileIds", List.of(fileId.toString()));
        payload.put("knowledgePageIds", List.of(pageId.toString()));
        payload.put("agentMentions", List.of(Map.of(
                "id", "root-cause-analyzer",
                "name", "Root cause"
        )));

        UniversalRequest request = AgentTaskRuntimeRequestInput.from(task, payload, objectMapper).toRequest();

        assertThat(request.query()).isEqualTo("Разбери падение checkout-тестов");
        assertThat(request.context()).isEqualTo("Логи запуска #42");
        assertThat(request.mode()).isEqualTo(InteractionMode.AGENT);
        assertThat(request.modelName()).isEqualTo("qa-local");
        assertThat(request.sessionId()).isEqualTo(sessionId);
        assertThat(request.ragOptions().topK()).isEqualTo(7);
        assertThat(request.ragOptions().similarityThreshold()).isEqualTo(0.62);
        assertThat(request.fileIds()).containsExactly(fileId);
        assertThat(request.knowledgePageIds()).containsExactly(pageId);
        assertThat(request.agentMentions()).hasSize(1);
        assertThat(request.agentMentions().get(0).id()).isEqualTo("root-cause-analyzer");
    }

    @Test
    void fallsBackToAssignedAgentAndStableTaskSession() {
        UUID taskId = UUID.randomUUID();
        AgentTask task = task(taskId, "impact-analyzer");

        UniversalRequest first = AgentTaskRuntimeRequestInput.from(task, Map.of(), objectMapper).toRequest();
        UniversalRequest second = AgentTaskRuntimeRequestInput.from(task, Map.of(), objectMapper).toRequest();

        assertThat(first.query()).isEqualTo("impact-analyzer");
        assertThat(first.sessionId()).isEqualTo(second.sessionId());
        assertThat(first.modelName()).isEmpty();
    }

    @Test
    void rejectsMalformedSessionIdWithTypedValidationFailure() {
        AgentTask task = task(UUID.randomUUID(), "impact-analyzer");

        assertThatThrownBy(() -> AgentTaskRuntimeRequestInput.from(
                task,
                Map.of("query", "Проверь устойчивость входа", "sessionId", "not-a-uuid"),
                objectMapper
        ))
                .isInstanceOf(AgentTaskRuntimeRequestValidationException.class)
                .hasMessageContaining("sessionId")
                .satisfies(error -> assertThat(((AgentTaskRuntimeRequestValidationException) error).fieldName())
                        .isEqualTo("sessionId"));
    }

    @Test
    void rejectsMalformedRagOptionsWithTypedValidationFailure() {
        AgentTask task = task(UUID.randomUUID(), "impact-analyzer");

        assertThatThrownBy(() -> AgentTaskRuntimeRequestInput.from(
                task,
                Map.of("query", "Проверь устойчивость входа", "ragOptions", Map.of("topK", "not-a-number")),
                objectMapper
        ))
                .isInstanceOf(AgentTaskRuntimeRequestValidationException.class)
                .hasMessageContaining("ragOptions")
                .satisfies(error -> assertThat(((AgentTaskRuntimeRequestValidationException) error).fieldName())
                        .isEqualTo("ragOptions"));
    }

    @Test
    void rejectsMalformedFileIdsWithTypedValidationFailure() {
        AgentTask task = task(UUID.randomUUID(), "impact-analyzer");

        assertThatThrownBy(() -> AgentTaskRuntimeRequestInput.from(
                task,
                Map.of("query", "Проверь устойчивость входа", "fileIds", List.of("bad-file-id")),
                objectMapper
        ))
                .isInstanceOf(AgentTaskRuntimeRequestValidationException.class)
                .hasMessageContaining("fileIds")
                .satisfies(error -> assertThat(((AgentTaskRuntimeRequestValidationException) error).fieldName())
                        .isEqualTo("fileIds"));
    }

    @Test
    void rejectsMalformedAgentMentionsWithTypedValidationFailure() {
        AgentTask task = task(UUID.randomUUID(), "impact-analyzer");

        assertThatThrownBy(() -> AgentTaskRuntimeRequestInput.from(
                task,
                Map.of("query", "Проверь устойчивость входа", "agentMentions", "not-a-list"),
                objectMapper
        ))
                .isInstanceOf(AgentTaskRuntimeRequestValidationException.class)
                .hasMessageContaining("agentMentions")
                .satisfies(error -> assertThat(((AgentTaskRuntimeRequestValidationException) error).fieldName())
                        .isEqualTo("agentMentions"));
    }

    private AgentTask task(UUID id, String assignedAgent) {
        AgentTask task = new AgentTask();
        task.setId(id);
        task.setAssignedAgent(assignedAgent);
        return task;
    }
}
