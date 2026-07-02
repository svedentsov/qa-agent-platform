package com.svedentsov.qa.orchestration.runtime.taskboard;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentTaskBoardDefaultsTest {

    @Test
    void normalizesBoardNameWorkerAndFailureDefaults() {
        assertThat(AgentTaskBoardDefaults.boardName(null)).isEqualTo("Доска задач агентского режима");
        assertThat(AgentTaskBoardDefaults.boardName(new AgentTaskBoardRequest(
                "  Runtime board  ",
                null,
                null,
                null,
                null
        ))).isEqualTo("Runtime board");

        assertThat(AgentTaskBoardDefaults.workerId("  worker-1  ")).isEqualTo("worker-1");
        assertThat(AgentTaskBoardDefaults.workerId(" ")).isEqualTo("исполнитель-агентского-режима");
        assertThat(AgentTaskBoardDefaults.workerId("worker token=TOKEN_SECRET_WORKER_DEFAULT_20260630"))
                .isEqualTo("worker token=[скрыто]");
        assertThat(AgentTaskBoardDefaults.blockedReason(null)).isEqualTo("Достигнут лимит ошибок.");
        assertThat(AgentTaskBoardDefaults.failureResult(Map.of(), " "))
                .containsEntry("reason", "Задача завершилась ошибкой.");
        assertThat(AgentTaskFailureResultPayload.fromReason("custom failure").toMap())
                .containsEntry("reason", "custom failure");
        Map<String, Object> failurePayload = AgentTaskFailureResultPayload
                .fromReason("failure token=TOKEN_SECRET_TASK_FAILURE_PAYLOAD_20260630")
                .toMap();
        assertThat(failurePayload.get("reason").toString())
                .doesNotContain("TOKEN_SECRET_TASK_FAILURE_PAYLOAD_20260630")
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThatThrownBy(() -> failurePayload.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThat(AgentTaskBoardDefaults.failureResult(Map.of("attempt", 1), "ignored"))
                .containsEntry("attempt", 1);
    }

    @Test
    @SuppressWarnings("unchecked")
    void snapshotsProvidedFailureResultAndExportsDeepImmutableMap() {
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("status", "initial");
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("details", nested);

        Map<String, Object> normalized = AgentTaskBoardDefaults.failureResult(result, "ignored");
        nested.put("status", "mutated");
        Map<String, Object> normalizedDetails = (Map<String, Object>) normalized.get("details");

        assertThat(normalizedDetails).containsEntry("status", "initial");
        assertThatThrownBy(() -> normalized.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> normalizedDetails.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void normalizesProvidedFailureResultKeysAtBoundary() {
        Map nested = new LinkedHashMap();
        nested.put(456, "nested");
        nested.put(null, "ignored nested");
        Map result = new LinkedHashMap();
        result.put(123, "visible");
        result.put(null, "ignored root");
        result.put("nested", nested);

        Map<String, Object> normalized = AgentTaskBoardDefaults.failureResult((Map<String, Object>) result, "ignored");
        Map<String, Object> normalizedNested = (Map<String, Object>) normalized.get("nested");

        assertThat(normalized)
                .containsEntry("123", "visible")
                .doesNotContainKey(null);
        assertThat(normalized.containsKey(123)).isFalse();
        assertThat(normalizedNested)
                .containsEntry("456", "nested")
                .doesNotContainKey(null);
        assertThat(normalizedNested.containsKey(456)).isFalse();
    }

    @Test
    void trimsBlankValuesToNullForStoredTaskFields() {
        assertThat(AgentTaskBoardDefaults.trimToNull("  root-cause-analyzer  ")).isEqualTo("root-cause-analyzer");
        assertThat(AgentTaskBoardDefaults.trimToNull(" ")).isNull();
        assertThat(AgentTaskBoardDefaults.trimToNull(null)).isNull();
    }
}
