package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.agent.AgentResult;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AgentChildRuntimeResultMapperTest {

    private final AgentChildRuntimeResultMapper mapper = new AgentChildRuntimeResultMapper();

    @Test
    void mapsClassicChildResultWithVerifiableHandles() {
        UUID parentExecutionId = UUID.randomUUID();
        UUID childExecutionId = UUID.randomUUID();
        AgentResult result = new AgentResult(
                "test-designer",
                AgentResult.Status.SUCCESS,
                "Готово",
                Map.of(
                        "answer", "Сформирован чек-лист",
                        "artifactId", "artifact-1",
                        "url", "https://example.local/result"
                )
        );

        AgentRuntimeObservation observation = mapper.fromChildResult(
                "test-designer",
                result,
                parentExecutionId,
                childExecutionId
        );

        assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
        assertThat(observation.summary()).isEqualTo("Сформирован чек-лист");
        assertThat(observation.details())
                .containsEntry("target", "test-designer")
                .containsEntry("parentExecutionId", parentExecutionId.toString())
                .containsEntry("childExecutionId", childExecutionId.toString())
                .containsEntry("trajectoryExecutionId", childExecutionId.toString())
                .containsEntry("status", "SUCCESS")
                .containsEntry("summary", "Готово")
                .containsEntry("artifactId", "artifact-1")
                .containsEntry("url", "https://example.local/result")
                .containsEntry("hasVerifiableHandle", true)
                .containsEntry("verifiableHandleKeys", List.of(
                        "trajectoryExecutionId",
                        "artifactId",
                        "url",
                        "childExecutionId"
                ))
                .containsEntry("childResultSelfReportOnly", false);
        Map<?, ?> resultDetails = (Map<?, ?>) observation.details().get("resultDetails");
        assertThat(resultDetails.get("answer")).isEqualTo("[скрыто]");
        assertThat(resultDetails.get("artifactId")).isEqualTo("artifact-1");
        assertThat(resultDetails.get("url")).isEqualTo("https://example.local/result");
    }

    @Test
    void mapsChildRuntimeResultWithLastObservationHandles() {
        UUID parentExecutionId = UUID.randomUUID();
        UUID childExecutionId = UUID.randomUUID();
        AgentRuntimeObservation lastObservation = new AgentRuntimeObservation(
                "CALL_RAG",
                AgentRuntimeObservation.Status.SUCCESS,
                "Найдено подтверждение",
                Map.of("sourceId", "source-42")
        );
        AgentRuntimeResult result = new AgentRuntimeResult(
                "Итог дочернего runtime",
                false,
                List.of(lastObservation),
                List.of(Map.of("event", "agent_runtime_final_answer")),
                null,
                java.util.List.of()
        );

        AgentRuntimeObservation observation = mapper.fromChildRuntimeResult(
                "researcher",
                result,
                parentExecutionId,
                childExecutionId
        );

        assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
        assertThat(observation.summary()).isEqualTo("Итог дочернего runtime");
        assertThat(observation.details())
                .containsEntry("target", "researcher")
                .containsEntry("parentExecutionId", parentExecutionId.toString())
                .containsEntry("childExecutionId", childExecutionId.toString())
                .containsEntry("trajectoryExecutionId", childExecutionId.toString())
                .containsEntry("childRuntime", true)
                .containsEntry("completed", true)
                .containsEntry("finalAnswerLength", "Итог дочернего runtime".length())
                .containsEntry("observationCount", 1)
                .containsEntry("traceEventCount", 1)
                .containsEntry("lastCapabilityName", "CALL_RAG")
                .containsEntry("lastStatus", "SUCCESS")
                .containsEntry("sourceId", "source-42")
                .containsEntry("hasVerifiableHandle", true)
                .containsEntry("verifiableHandleKeys", List.of(
                        "trajectoryExecutionId",
                        "sourceId",
                        "childExecutionId"
                ))
                .containsEntry("childResultSelfReportOnly", false);
    }

    @Test
    void mapsMissingRuntimeResultWithoutSyntheticVerifiableFlags() {
        UUID parentExecutionId = UUID.randomUUID();
        UUID childExecutionId = UUID.randomUUID();

        AgentRuntimeObservation observation = mapper.fromChildRuntimeResult(
                "researcher",
                null,
                parentExecutionId,
                childExecutionId
        );

        assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.FAILURE);
        assertThat(observation.details())
                .containsEntry("target", "researcher")
                .containsEntry("parentExecutionId", parentExecutionId.toString())
                .containsEntry("childExecutionId", childExecutionId.toString())
                .containsEntry("childRuntime", true)
                .doesNotContainKeys("hasVerifiableHandle", "verifiableHandleKeys", "childResultSelfReportOnly");
    }
}
