package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentTaskBoardWorkerResultPayloadTest {

    @Test
    void fromMessageKeepsLegacyMessageKey() {
        assertThat(AgentTaskBoardWorkerResultPayload.fromMessage("Задача завершена.").toMap())
                .containsOnlyKeys("message")
                .containsEntry("message", "Задача завершена.");
    }

    @Test
    void fromCommandKeepsProvidedWorkerResult() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("attempt", null);

        Map<String, Object> payload = AgentTaskBoardWorkerResultPayload.fromCommand(
                new AgentTaskBoardApiDtos.WorkerCommand("worker-1", 30L, "Готово", result),
                "Дефолтное сообщение"
        );

        assertThat(payload).containsEntry("attempt", null);
        assertThatThrownBy(() -> payload.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void fromCommandExportsNestedWorkerResultAsDeepImmutableSnapshot() {
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("status", "исходный");
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("details", nested);

        Map<String, Object> payload = AgentTaskBoardWorkerResultPayload.fromCommand(
                new AgentTaskBoardApiDtos.WorkerCommand("worker-1", 30L, "Готово", result),
                "Дефолтное сообщение"
        );

        nested.put("status", "измененный");
        Map<String, Object> details = (Map<String, Object>) payload.get("details");
        assertThat(details).containsEntry("status", "исходный");
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void fromCommandRedactsNestedWorkerResultBeforeReturningPayload() {
        String secret = "TOKEN_SECRET_WORKER_RESULT_MAP_20260702";
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("optional", null);
        nested.put("authorization", "Bearer " + secret);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("details", nested);
        result.put("items", List.of("token=" + secret));

        Map<String, Object> payload = AgentTaskBoardWorkerResultPayload.fromCommand(
                new AgentTaskBoardApiDtos.WorkerCommand("worker-1", 30L, "Готово", result),
                "Дефолтное сообщение"
        );

        Map<String, Object> details = (Map<String, Object>) payload.get("details");
        assertThat(details)
                .containsEntry("optional", null)
                .containsEntry("authorization", AgentRuntimeRedactor.REDACTED);
        assertThat(payload.toString())
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain(secret);
    }

    @Test
    void fromMessageRedactsSecretBeforeReturningFallbackPayload() {
        String secret = "TOKEN_SECRET_WORKER_RESULT_PAYLOAD_20260630";

        Map<String, Object> payload = AgentTaskBoardWorkerResultPayload
                .fromMessage("done token=" + secret)
                .toMap();

        assertThat(payload.toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(payload.get("message").toString()).contains(AgentRuntimeRedactor.REDACTED);
    }

    @Test
    void fromCommandFallsBackToTypedMessageWhenWorkerResultIsBlank() {
        assertThat(AgentTaskBoardWorkerResultPayload.fromCommand(
                new AgentTaskBoardApiDtos.WorkerCommand("worker-1", 30L, "Готово", Map.of()),
                "Задача завершена через API управления."
        ))
                .containsOnlyKeys("message")
                .containsEntry("message", "Задача завершена через API управления.");
    }
}
