package com.svedentsov.qa.agent.performance.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.git.tools.GitApiClient;
import com.svedentsov.qa.agent.performance.model.PerformanceBottleneckReport;
import com.svedentsov.qa.agent.performance.tool.PerformanceAntiPatternDetector;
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

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PerformanceBottleneckFinderAgentTest {

    @Mock
    private GitApiClient gitApiClient;

    @Mock
    private LlmClient llmClient;

    @Mock
    private PromptService promptService;

    @Test
    void analyzesInlineSourceAndPreservesExactLlmUsage() {
        ObjectMapper objectMapper = new ObjectMapper();
        PerformanceBottleneckFinderAgent agent = new PerformanceBottleneckFinderAgent(
                gitApiClient,
                new PerformanceAntiPatternDetector(),
                llmClient,
                promptService,
                objectMapper,
                new JsonExtractorUtil(objectMapper)
        );
        String filePath = "src/main/java/com/acme/OrderService.java";
        String code = """
                package com.acme;
                class OrderService {
                    private OrderRepository orderRepository;
                    void load(Iterable<Long> ids) {
                        for (Long id : ids) {
                            orderRepository.findById(id);
                        }
                    }
                }
                """;
        String response = """
                {
                  "filePath": "src/main/java/com/acme/OrderService.java",
                  "lines": "6-8",
                  "antiPatternType": "DB_CALL_IN_LOOP",
                  "severity": "HIGH",
                  "explanation": "A repository query is executed for every id.",
                  "suggestedFix": "Load all entities with one batched query."
                }
                """;

        when(promptService.renderAsync(eq("performanceBottleneckPrompt"), anyMap()))
                .thenReturn(Mono.just("prompt"));
        when(llmClient.callChatWithTokenUsage(
                any(Prompt.class),
                eq(ModelCapability.BALANCED),
                eq(true),
                eq(false)
        )).thenReturn(Mono.just(new LlmClient.TokenUsageResult(response, 321, 87, "gpt-oss:20b")));

        AgentContext context = new AgentContext(Map.of(
                "changedFiles", List.of(filePath),
                "fileContents", Map.of(filePath, code)
        ));

        assertThat(agent.canHandle(context)).isTrue();
        StepVerifier.create(agent.execute(context))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
                    assertThat(result.details())
                            .containsEntry("filesAnalyzed", 1)
                            .containsEntry("detectorCallsCount", 1)
                            .containsEntry("antiPatternCount", 1)
                            .containsEntry("performanceFindingCount", 1)
                            .containsEntry("llmCallsCount", 1)
                            .containsEntry("toolCallCount", 1)
                            .containsEntry("successfulToolCalls", 1)
                            .containsEntry("toolErrorCount", 0)
                            .containsEntry("answersUsingToolResult", 1)
                            .containsEntry("toolRetries", 0)
                            .containsEntry("retryCount", 0)
                            .containsEntry("validToolArgs", 1)
                            .containsEntry("correctToolChoices", 1)
                            .containsEntry("toolNeededCases", 1)
                            .containsEntry("requiredCalls", 1)
                            .containsEntry("missedRequiredCalls", 0)
                            .containsEntry("unnecessaryCalls", 0)
                            .containsEntry("timeoutCount", 0)
                            .containsEntry("fallbackUsed", 0)
                            .containsEntry("inputTokens", 321L)
                            .containsEntry("outputTokens", 87L)
                            .containsEntry("totalTokens", 408L)
                            .containsEntry("modelName", "gpt-oss:20b");
                    PerformanceBottleneckReport report =
                            (PerformanceBottleneckReport) result.details().get("performanceReport");
                    assertThat(report.findings()).singleElement()
                            .satisfies(finding -> {
                                assertThat(finding.antiPatternType()).isEqualTo("DB_CALL_IN_LOOP");
                                assertThat(finding.severity()).isEqualTo("HIGH");
                            });
                })
                .verifyComplete();

        verifyNoInteractions(gitApiClient);
    }
}
