package com.svedentsov.qa.orchestration.runtime.taskboard;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentTaskExecutionResultPayloadTest {

    @Test
    void rendersSuccessfulRuntimeResultPayload() {
        AgentTask task = task();
        AgentRuntimeResult result = new AgentRuntimeResult(
                "Готовый результат",
                false,
                List.of(),
                List.of(Map.of("event", "agent_runtime_final_answer"))
        );

        Map<String, Object> payload = AgentTaskExecutionResultPayload.fromResult(task, "worker-1", result).toMap();

        assertThat(payload)
                .containsEntry("immutable", true)
                .containsEntry("taskId", task.getId().toString())
                .containsEntry("boardId", task.getBoardId().toString())
                .containsEntry("workerId", "worker-1")
                .containsEntry("status", "SUCCEEDED")
                .containsEntry("completed", true)
                .containsEntry("finalAnswer", "Готовый результат")
                .containsEntry("observationCount", 0);
        assertThat(payload.get("trace")).isEqualTo(List.of(Map.of("event", "agent_runtime_final_answer")));
        assertThat(payload.get("completedAt")).isInstanceOf(String.class);
        assertThatThrownBy(() -> payload.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> trace(payload).getFirst().put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void rendersFailurePayloadWithoutSuccessOnlyFields() {
        AgentTask task = task();

        Map<String, Object> payload = AgentTaskExecutionResultPayload
                .fromFailure(task, "worker-2", new IllegalStateException("сломалось"), "сломалось")
                .toMap();

        assertThat(payload)
                .containsEntry("immutable", true)
                .containsEntry("taskId", task.getId().toString())
                .containsEntry("boardId", task.getBoardId().toString())
                .containsEntry("workerId", "worker-2")
                .containsEntry("status", "FAILED")
                .containsEntry("errorType", "IllegalStateException")
                .containsEntry("error", "сломалось")
                .doesNotContainKeys("completed", "finalAnswer", "observationCount", "trace");
        assertThat(payload.get("completedAt")).isInstanceOf(String.class);
    }

    @Test
    void redactsSecretsInSuccessTraceAndFailureErrorPayloads() {
        AgentTask task = task();
        String secret = "TOKEN_SECRET_RESULT_PAYLOAD_20260630";
        AgentRuntimeResult result = new AgentRuntimeResult(
                "Done token=" + secret,
                false,
                List.of(),
                List.of(Map.of(
                        "event", "agent_runtime_final_answer",
                        "details", Map.of(
                                "content", "raw token=" + secret,
                                "token", secret
                        )
                ))
        );

        Map<String, Object> successPayload = AgentTaskExecutionResultPayload
                .fromResult(task, "worker-1", result)
                .toMap();
        Map<String, Object> failurePayload = AgentTaskExecutionResultPayload
                .fromFailure(task, "worker-2", new IllegalStateException("boom"), "token=" + secret)
                .toMap();

        assertThat(successPayload.toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(failurePayload.toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
    }

    @Test
    void redactsSecretLikeWorkerIdInResultPayload() {
        AgentTask task = task();
        String secret = "TOKEN_SECRET_WORKER_RESULT_PAYLOAD_20260630";

        Map<String, Object> payload = AgentTaskExecutionResultPayload
                .fromFailure(task, "worker token=" + secret, new IllegalStateException("boom"), "boom")
                .toMap();

        assertThat(payload.get("workerId").toString())
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain(secret);
    }

    @Test
    void rendersRussianFallbackWhenFailureTypeIsUnknown() {
        AgentTask task = task();

        Map<String, Object> payload = AgentTaskExecutionResultPayload
                .fromFailure(task, "worker-2", null, null)
                .toMap();

        assertThat(payload)
                .containsEntry("errorType", "Неизвестный тип ошибки")
                .containsEntry("error", "Неизвестная ошибка");
    }

    private AgentTask task() {
        AgentTask task = new AgentTask();
        task.setId(UUID.randomUUID());
        task.setBoardId(UUID.randomUUID());
        return task;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> trace(Map<String, Object> payload) {
        return (List<Map<String, Object>>) payload.get("trace");
    }
}
