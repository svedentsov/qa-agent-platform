package com.svedentsov.qa.orchestration.runtime.taskboard;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentTaskExecutionResultPayloadTest {

    @Test
    void rendersSuccessfulRuntimeResultPayload() {
        AgentTask task = task();
        AgentRuntimeResult result = new AgentRuntimeResult(
                "Готовый результат",
                false,
                List.of(),
                List.of(Map.of("event", "agent_runtime_final_answer")),
                null,
                java.util.List.of()
        );

        Map<String, Object> payload = AgentTaskExecutionResultPayload.fromResult(task, "worker-1", result, Instant.now()).toMap();

        assertThat(payload)
                .containsEntry("immutable", true)
                .containsEntry("taskId", task.getId().toString())
                .containsEntry("boardId", task.getBoardId().toString())
                .containsEntry("workerId", "worker-1")
                .containsEntry("status", "SUCCEEDED")
                .containsEntry("completed", true)
                .containsEntry("runtimeStatus", "COMPLETED")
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
                .fromFailure(task, "worker-2", new IllegalStateException("сломалось"), "сломалось", Instant.now())
                .toMap();

        assertThat(payload)
                .containsEntry("immutable", true)
                .containsEntry("taskId", task.getId().toString())
                .containsEntry("boardId", task.getBoardId().toString())
                .containsEntry("workerId", "worker-2")
                .containsEntry("status", "FAILED")
                .containsEntry("runtimeStatus", "FAILED")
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
                )),
                null,
                java.util.List.of()
        );

        Map<String, Object> successPayload = AgentTaskExecutionResultPayload
                .fromResult(task, "worker-1", result, Instant.now())
                .toMap();
        Map<String, Object> failurePayload = AgentTaskExecutionResultPayload
                .fromFailure(task, "worker-2", new IllegalStateException("boom"), "token=" + secret, Instant.now())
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
                .fromFailure(task, "worker token=" + secret, new IllegalStateException("boom"), "boom", Instant.now())
                .toMap();

        assertThat(payload.get("workerId").toString())
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain(secret);
    }

    @Test
    void rendersRussianFallbackWhenFailureTypeIsUnknown() {
        AgentTask task = task();

        Map<String, Object> payload = AgentTaskExecutionResultPayload
                .fromFailure(task, "worker-2", null, null, Instant.now())
                .toMap();

        assertThat(payload)
                .containsEntry("errorType", "Неизвестный тип ошибки")
                .containsEntry("error", "Неизвестная ошибка");
    }

    @Test
    void keepsTypedRuntimeFailureStatusWhenPartialAnswerExists() {
        AgentRuntimeResult result = new AgentRuntimeResult(
                "Частичный ответ",
                true,
                List.of(),
                List.of(),
                AgentRuntimeStatus.BUDGET_EXHAUSTED,
                java.util.List.of()
        );

        Map<String, Object> payload = AgentTaskExecutionResultPayload
                .fromResult(task(), "worker-3", result, Instant.now())
                .toMap();

        assertThat(payload)
                .containsEntry("status", "FAILED")
                .containsEntry("completed", false)
                .containsEntry("runtimeStatus", "BUDGET_EXHAUSTED")
                .containsEntry("finalAnswer", "Частичный ответ");
    }

    @Test
    void nullResultAndTaskProduceFailClosedMinimalPayload() {
        AgentTaskExecutionResultPayload payload = AgentTaskExecutionResultPayload
                .fromResult(null, null, null, Instant.now());

        assertThat(payload.toMap())
                .containsEntry("status", "FAILED")
                .containsEntry("observationCount", 0)
                .containsEntry("finalAnswer", "")
                .containsEntry("taskId", null)
                .containsEntry("boardId", null)
                .containsEntry("trace", List.of())
                .doesNotContainKeys("completed", "runtimeStatus");
        assertThat(payload.statusOrSucceeded()).isEqualTo("FAILED");
    }

    @Test
    void legacyResultWithNullNestedFieldsIsNormalizedAtPayloadBoundary() {
        AgentRuntimeResult result = mock(AgentRuntimeResult.class);
        when(result.completed()).thenReturn(false);
        when(result.status()).thenReturn(null);
        when(result.finalAnswer()).thenReturn(null);
        when(result.observations()).thenReturn(null);
        when(result.trace()).thenReturn(null);

        Map<String, Object> payload = AgentTaskExecutionResultPayload
                .fromResult(task(), "worker", result, Instant.now()).toMap();

        assertThat(payload)
                .containsEntry("status", "FAILED")
                .containsEntry("completed", false)
                .containsEntry("observationCount", 0)
                .containsEntry("trace", List.of())
                .doesNotContainKey("runtimeStatus");
    }

    @Test
    void optionalMapFieldsAndStatusFallbackCoverBothSides() {
        AgentTaskExecutionResultPayload empty = new AgentTaskExecutionResultPayload(
                "now", null, null, null, " ", null,
                null, null, null, null, null);
        AgentTaskRuntimeRequestValidationException validation =
                AgentTaskRuntimeRequestValidationException.invalidField(
                        "sessionId", new IllegalArgumentException("bad"));

        assertThat(empty.toMap()).doesNotContainKeys(
                "completed", "runtimeStatus", "finalAnswer", "observationCount", "trace", "errorType", "error");
        assertThat(empty.statusOrSucceeded()).isEqualTo("SUCCEEDED");
        assertThat(AgentTaskExecutionResultPayload.fromFailure(
                null, null, validation, "validation failed", Instant.now()).toMap())
                .containsEntry("errorType", AgentTaskRuntimeRequestValidationException.FAILURE_TYPE);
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
