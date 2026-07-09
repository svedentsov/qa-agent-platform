package com.svedentsov.qa.optimization;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.optimization.model.PrioritizedBacklog;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PrioritizationAgentTest {

    @Test
    void returnsFallbackBacklogWhenLlmFailsAfterHealthAggregation() {
        ProjectHealthAggregatorService healthAggregatorService = mock(ProjectHealthAggregatorService.class);
        LlmClient llmClient = mock(LlmClient.class);
        PromptService promptService = mock(PromptService.class);
        PrioritizationAgent agent = new PrioritizationAgent(
                healthAggregatorService,
                llmClient,
                promptService,
                new ObjectMapper(),
                new JsonExtractorUtil(new ObjectMapper())
        );
        String goal = "В следующем спринте нужно повысить надежность платежных callback и refund webhook.";

        when(healthAggregatorService.aggregateHealthReports(any(AgentContext.class)))
                .thenReturn(CompletableFuture.completedFuture(Map.of(
                        "testDebtReport", Map.of("source", "test"),
                        "bugPatternReport", Map.of("source", "test")
                )));
        when(promptService.renderAsync(anyString(), anyMap())).thenReturn(Mono.just("prompt"));
        when(llmClient.callChat(any(Prompt.class), eq(ModelCapability.BALANCED), eq(true)))
                .thenReturn(Mono.error(new RuntimeException("LLM unavailable")));

        AgentResult result = agent.execute(new AgentContext(Map.of("goal", goal))).block();

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
        assertThat(result.summary())
                .contains("fallback")
                .contains("taskCount=3")
                .contains("refund webhook");
        assertThat(result.details()).containsEntry("fallback", true);
        assertThat(result.details().get("prioritizedBacklog")).isInstanceOf(PrioritizedBacklog.class);
    }
}
