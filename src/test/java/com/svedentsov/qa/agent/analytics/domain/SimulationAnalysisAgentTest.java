package com.svedentsov.qa.agent.analytics.domain;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SimulationAnalysisAgentTest {

    private final SimulationAnalysisAgent agent = new SimulationAnalysisAgent();

    @Test
    void summarizesRisksFromSimulationResults() {
        AgentResult result = agent.execute(new AgentContext(Map.of(
                "simulationResults", Map.of(
                        "scenarios", List.of(
                                Map.of("name", "happy path payment", "status", "PASS", "successRate", 1.0),
                                Map.of("name", "3ds callback retry", "successRate", 0.91, "errorRate", 0.09, "latencyMs", 1400)
                        )
                )
        ))).block();

        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
        assertThat(result.summary()).contains("2 scenarios").contains("1 risks").contains("WARN");

        @SuppressWarnings("unchecked")
        Map<String, Object> analysis = (Map<String, Object>) result.details().get("simulationAnalysis");
        assertThat(analysis).containsEntry("overallStatus", "WARN");
        assertThat(analysis).containsEntry("scenarioCount", 2);
        assertThat(analysis).containsEntry("riskCount", 1);

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> risks = (List<Map<String, Object>>) analysis.get("risks");
        assertThat(risks).first().satisfies(risk -> {
            assertThat(risk).containsEntry("scenario", "3ds callback retry");
            assertThat(String.valueOf(risk.get("reason"))).contains("successRate=0.91");
        });
    }

    @Test
    void rejectsMissingScenarios() {
        AgentResult result = agent.execute(new AgentContext(Map.of("simulationResults", Map.of()))).block();

        assertThat(result.status()).isEqualTo(AgentResult.Status.FAILURE);
        assertThat(result.summary()).contains("scenarios");
    }
}
