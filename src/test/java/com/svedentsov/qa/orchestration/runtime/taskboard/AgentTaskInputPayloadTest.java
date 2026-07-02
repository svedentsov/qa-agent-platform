package com.svedentsov.qa.orchestration.runtime.taskboard;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.exc.MismatchedInputException;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentTaskInputPayloadTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void readsPayloadAndExposesSessionIdAndQuery() throws Exception {
        UUID sessionId = UUID.randomUUID();
        AgentTask task = task("""
                {"sessionId":"%s","query":"  Проверь поздний результат  ","task":"fallback"}
                """.formatted(sessionId));

        AgentTaskInputPayload payload = AgentTaskInputPayload.fromTask(task, objectMapper);

        assertThat(payload.sessionId()).isEqualTo(sessionId);
        assertThat(payload.queryOrAssignedAgent(task)).isEqualTo("Проверь поздний результат");
        assertThat(payload.values()).containsEntry("task", "fallback");
    }

    @Test
    void returnsEmptyPayloadForBlankInput() throws Exception {
        AgentTask task = task("   ");
        task.setAssignedAgent("root-cause-analyzer");

        AgentTaskInputPayload payload = AgentTaskInputPayload.fromTask(task, objectMapper);

        assertThat(payload.values()).isEmpty();
        assertThat(payload.sessionId()).isNull();
        assertThat(payload.queryOrAssignedAgent(task)).isEqualTo("root-cause-analyzer");
    }

    @Test
    void usesTaskAndPromptFallbacksBeforeAssignedAgent() throws Exception {
        AgentTask fromTask = task("""
                {"query":" ","task":"  Разбери flaky-тест  ","prompt":"prompt fallback"}
                """);
        fromTask.setAssignedAgent("assigned-agent");
        AgentTask fromPrompt = task("""
                {"query":" ","task":" ","prompt":"  Сверь регрессию  "}
                """);
        fromPrompt.setAssignedAgent("assigned-agent");

        assertThat(AgentTaskInputPayload.fromTask(fromTask, objectMapper).queryOrAssignedAgent(fromTask))
                .isEqualTo("Разбери flaky-тест");
        assertThat(AgentTaskInputPayload.fromTask(fromPrompt, objectMapper).queryOrAssignedAgent(fromPrompt))
                .isEqualTo("Сверь регрессию");
    }

    @Test
    void throwsForMalformedJsonAndInvalidSessionIdInStrictHelpers() {
        assertThatThrownBy(() -> AgentTaskInputPayload.fromTask(task("{bad-json"), objectMapper))
                .isInstanceOf(JsonProcessingException.class);

        assertThatThrownBy(() -> AgentTaskInputPayload
                .fromTask(task("{\"sessionId\":\"not-a-uuid\"}"), objectMapper)
                .sessionId())
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void throwsForNonObjectJsonPayload() {
        assertThatThrownBy(() -> AgentTaskInputPayload.fromTask(task("null"), objectMapper))
                .isInstanceOf(MismatchedInputException.class)
                .hasMessageContaining("Полезная нагрузка JSON должна быть объектом");
    }

    @Test
    void rejectsInvalidScopedSessionIdAtInputBoundary() {
        assertThatThrownBy(() -> AgentTaskInputPayload
                .fromApi(Map.of("sessionId", "not-a-uuid"))
                .withScopedSessionId(UUID.randomUUID()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void fromApiSnapshotsNestedValuesAndExportsDeepImmutablePayload() {
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("status", "исходный");
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("context", nested);

        AgentTaskInputPayload payload = AgentTaskInputPayload.fromApi(input);

        nested.put("status", "измененный");
        Map<String, Object> context = (Map<String, Object>) payload.values().get("context");
        assertThat(context).containsEntry("status", "исходный");
        assertThatThrownBy(() -> payload.values().put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> context.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void fromApiNormalizesRawJsonObjectKeysAtBoundary() {
        Map nested = new LinkedHashMap();
        nested.put(456, "вложенное значение");
        Map input = new LinkedHashMap();
        input.put(123, "значение");
        input.put(null, "лишнее значение");
        input.put("nested", nested);

        AgentTaskInputPayload payload = AgentTaskInputPayload.fromApi((Map<String, Object>) input);

        assertThat(payload.values())
                .containsEntry("123", "значение")
                .doesNotContainKey(null);
        Map<String, Object> nestedPayload = (Map<String, Object>) payload.values().get("nested");
        assertThat(nestedPayload).containsEntry("456", "вложенное значение");
    }

    private static AgentTask task(String inputPayload) {
        AgentTask task = new AgentTask();
        task.setInputPayload(inputPayload);
        return task;
    }
}
