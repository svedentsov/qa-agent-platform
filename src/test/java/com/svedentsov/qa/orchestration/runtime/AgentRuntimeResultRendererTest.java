package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.agent.AgentResult;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeResultRendererTest {

    @Test
    @SuppressWarnings("unchecked")
    void pipelineObservationExportsImmutableDetailsAndStepMaps() {
        AgentRuntimeObservation observation = AgentRuntimeResultRenderer.pipelineObservation(
                "release-pipeline",
                List.of(new AgentResult(
                        "release-step",
                        AgentResult.Status.SUCCESS,
                        "Конвейер завершен",
                        Map.of("answer", "готово")
                ))
        );

        Map<String, Object> details = observation.details();
        List<Map<String, Object>> steps = (List<Map<String, Object>>) details.get("steps");
        Map<String, Object> firstStep = steps.getFirst();

        assertThat(details)
                .containsEntry("pipelineName", "release-pipeline")
                .containsEntry("stepCount", 1);
        assertThat(firstStep)
                .containsEntry("agentName", "release-step")
                .containsEntry("status", "SUCCESS")
                .containsEntry("summary", "Конвейер завершен");
        assertThatThrownBy(() -> details.put("later", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> steps.add(Map.of("late", true)))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> firstStep.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void summaryOrStatusUsesRussianStatusFallback() {
        AgentResult result = new AgentResult(
                "approval-step",
                AgentResult.Status.PENDING,
                "",
                Map.of()
        );

        assertThat(AgentRuntimeResultRenderer.summaryOrStatus(result))
                .isEqualTo("Статус: ожидает подтверждения");
    }
}
