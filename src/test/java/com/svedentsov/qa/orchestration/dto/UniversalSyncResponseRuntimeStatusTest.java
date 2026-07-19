package com.svedentsov.qa.orchestration.dto;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.routing.QueryIntent;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class UniversalSyncResponseRuntimeStatusTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void serializesNonSuccessRuntimeStatusWithoutInferringItFromAnswer() throws Exception {
        UniversalSyncResponse response = new UniversalSyncResponse(
                "Частичный ответ уже сформирован.",
                null,
                null,
                null,
                null,
                null,
                null,
                QueryIntent.AGENT_WORKFLOW,
                null,
                null,
                null,
                null,
                AgentRuntimeStatus.BUDGET_EXHAUSTED
        );

        JsonNode payload = objectMapper.readTree(objectMapper.writeValueAsString(response));

        assertThat(payload.path("answer").asText()).isEqualTo("Частичный ответ уже сформирован.");
        assertThat(payload.path("runtimeStatus").asText()).isEqualTo("BUDGET_EXHAUSTED");
    }

    @Test
    void aggregatesRuntimeStatusFromStructuredDonePart() {
        UniversalSyncResponse response = UniversalSyncResponse.from(
                List.of(
                        new UniversalResponse.Content("Частичный ответ"),
                        new UniversalResponse.Done("Тайм-аут", AgentRuntimeStatus.TIMEOUT)
                ),
                QueryIntent.AGENT_WORKFLOW
        );

        assertThat(response.answer()).isEqualTo("Частичный ответ");
        assertThat(response.runtimeStatus()).isEqualTo(AgentRuntimeStatus.TIMEOUT);
    }
}
