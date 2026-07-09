package com.svedentsov.qa.agent.ux.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ux.model.SimulationReport;
import com.svedentsov.qa.agent.ux.tools.PlaywrightActionService;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.prompts.PromptService;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class UserBehaviorSimulatorAgentTest {

    @Test
    void dryRunSummaryExposesOutcomeStepCountAndSummary() {
        UserBehaviorSimulatorAgent agent = new UserBehaviorSimulatorAgent(
                mock(PlaywrightActionService.class),
                mock(LlmClient.class),
                mock(PromptService.class),
                new ObjectMapper(),
                mock(JsonExtractorUtil.class)
        );

        AgentResult result = agent.execute(new AgentContext(Map.of(
                "startUrl", "http://127.0.0.1:8080/actuator/health",
                "goal", "Проверить health endpoint",
                "dryRun", true
        ))).block();

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
        assertThat(result.summary())
                .contains("finalOutcome=SUCCESS")
                .contains("steps=0")
                .contains("summary=Dry run: browser simulation request validated");
        assertThat(result.details())
                .containsEntry("finalOutcome", "SUCCESS")
                .containsEntry("stepCount", 0);
        assertThat(result.details().get("simulationReport"))
                .isInstanceOfSatisfying(SimulationReport.class, report -> assertThat(report.summary())
                        .contains("finalOutcome=SUCCESS")
                        .contains("steps=0")
                        .contains("summary=Dry run: browser simulation request validated"));
    }
}
