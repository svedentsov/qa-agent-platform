package com.svedentsov.qa.agent.datageneration.impl;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.datageneration.domain.DataSubsetService;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.prompts.PromptService;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class DataSubsetMaskerAgentTest {

    @Test
    void missingRequiredFieldsReturnFailureWithoutLlmOrSqlExecution() {
        LlmClient llmClient = mock(LlmClient.class);
        PromptService promptService = mock(PromptService.class);
        DataSubsetService dataSubsetService = mock(DataSubsetService.class);
        DataSubsetMaskerAgent agent = new DataSubsetMaskerAgent(llmClient, promptService, dataSubsetService);

        StepVerifier.create(agent.execute(new AgentContext(Map.of("dryRun", true))))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentResult.Status.FAILURE);
                    assertThat(result.summary()).contains("requires tableSchema and goal");
                    assertThat(result.details().get("missingFields").toString())
                            .contains("tableSchema")
                            .contains("goal");
                })
                .verifyComplete();

        verifyNoInteractions(llmClient, promptService, dataSubsetService);
    }
}
