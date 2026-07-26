package com.svedentsov.qa.agent.analytics.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.analytics.model.CustomerImpactReport;
import com.svedentsov.qa.agent.git.tools.GitApiClient;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CustomerImpactAnalyzerAgentTest {

    @Mock
    private GitApiClient gitApiClient;

    @Mock
    private LlmClient llmClient;

    @Mock
    private PromptService promptService;

    @Test
    void analyzesInlineDiffAndPreservesExactProviderUsage() {
        ObjectMapper objectMapper = new ObjectMapper();
        CustomerImpactAnalyzerAgent agent = new CustomerImpactAnalyzerAgent(
                gitApiClient,
                llmClient,
                promptService,
                objectMapper,
                new JsonExtractorUtil(objectMapper)
        );
        String response = """
                {
                  "analyses": [
                    {
                      "impactedUserGroup": "support agents",
                      "impactArea": "refund workflow",
                      "severity": "high",
                      "summary": "The shorter refund window can reject previously valid requests.",
                      "recommendation": "Notify users and add a migration period."
                    }
                  ]
                }
                """;
        when(promptService.renderAsync(eq("customerImpactAnalyzerPrompt"), anyMap()))
                .thenReturn(Mono.just("analyze customer impact"));
        when(llmClient.callChatWithTokenUsage(
                any(Prompt.class),
                eq(ModelCapability.BALANCED),
                eq(true),
                eq(false)
        )).thenReturn(Mono.just(new LlmClient.TokenUsageResult(response, 410, 96, "gpt-oss:20b")));

        AgentContext context = new AgentContext(Map.of(
                "codeDiff", """
                        - private static final int REFUND_DAYS = 21;
                        + private static final int REFUND_DAYS = 7;
                        """
        ));

        assertThat(agent.canHandle(context)).isTrue();
        StepVerifier.create(agent.execute(context))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
                    assertThat(result.details())
                            .containsEntry("impactAnalysisCount", 1)
                            .containsEntry("highImpactFindingCount", 1L)
                            .containsEntry("impactSource", "llm_analysis_of_code_diff")
                            .containsEntry("inputTokens", 410L)
                            .containsEntry("outputTokens", 96L)
                            .containsEntry("totalTokens", 506L)
                            .containsEntry("modelName", "gpt-oss:20b");
                    CustomerImpactReport report =
                            (CustomerImpactReport) result.details().get("customerImpactReport");
                    assertThat(report.analyses()).singleElement()
                            .satisfies(analysis -> {
                                assertThat(analysis.impactedUserGroup()).isEqualTo("support agents");
                                assertThat(analysis.severity()).isEqualTo("high");
                            });
                    assertThat(result.details()).doesNotContainKeys(
                            "automationRoi",
                            "deflectionRate",
                            "slaValueScore",
                            "timeSavedMinutes"
                    );
                })
                .verifyComplete();

        verifyNoInteractions(gitApiClient);
    }
}
