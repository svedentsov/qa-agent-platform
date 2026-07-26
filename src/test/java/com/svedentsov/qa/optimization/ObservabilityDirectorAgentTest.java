package com.svedentsov.qa.optimization;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.optimization.model.TraceAnalysisReport;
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
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ObservabilityDirectorAgentTest {

    @Mock
    private LlmClient llmClient;

    @Mock
    private PromptService promptService;

    @Test
    void preservesExactUsageAndOnlyExplicitTraceSignals() {
        AgentMetadata metadata = ObservabilityDirectorAgent.class.getAnnotation(AgentMetadata.class);
        assertThat(metadata).isNotNull();
        assertThat(metadata.level()).isEqualTo(AgentLevel.L4);
        assertThat(metadata.category()).isEqualTo(AgentCategory.PERFORMANCE);

        ObjectMapper objectMapper = new ObjectMapper();
        ObservabilityDirectorAgent agent = new ObservabilityDirectorAgent(
                llmClient,
                promptService,
                objectMapper,
                new JsonExtractorUtil(objectMapper)
        );
        String response = """
                {
                  "summary": "The database span is the primary bottleneck.",
                  "totalDuration": 1,
                  "bottleneck": {
                    "operationName": "wrong.operation",
                    "duration": 1,
                    "percentageOfTotal": 100
                  },
                  "performanceSpikes": [{
                    "operationName": "wrong.spike",
                    "duration": 9999
                  }],
                  "recommendations": ["Add an index."]
                }
                """;
        when(promptService.renderAsync(eq("observabilityDirectorPrompt"), anyMap()))
                .thenReturn(Mono.just("prompt"));
        when(llmClient.callChatWithTokenUsage(
                any(Prompt.class),
                eq(ModelCapability.BALANCED),
                eq(true),
                eq(false)
        )).thenReturn(Mono.just(new LlmClient.TokenUsageResult(response, 520, 148, "gpt-oss:20b")));

        AgentContext context = new AgentContext(Map.of(
                "traceData", List.of(Map.of(
                        "operationName", "database.query",
                        "durationMillis", 700
                ), Map.of(
                        "operationName", "model.inference",
                        "durationMillis", 600
                ), Map.of(
                        "operationName", "response.compose",
                        "durationMillis", 120
                )),
                "traceSignals", Map.of(
                        "traced_tool_calls", 3,
                        "tool_call_count", 4,
                        "evaluated_runs", 10,
                        "recovered_failures", 1,
                        "recoverable_failures", 2,
                        "unsupported_counter", 99,
                        "successful_replays", -1
                )
        ));

        StepVerifier.create(agent.execute(context))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
                    assertThat(result.details())
                            .containsEntry("inputTokens", 520L)
                            .containsEntry("outputTokens", 148L)
                            .containsEntry("totalTokens", 668L)
                            .containsEntry("modelName", "gpt-oss:20b")
                            .containsEntry("traced_tool_calls", 3)
                            .containsEntry("tool_call_count", 4)
                            .containsEntry("evaluated_runs", 10)
                            .containsEntry("recovered_failures", 1)
                            .containsEntry("recoverable_failures", 2)
                            .doesNotContainKeys("unsupported_counter", "successful_replays");
                    assertThat(result.details().get("traceAnalysisReport"))
                            .isInstanceOfSatisfying(TraceAnalysisReport.class, report -> {
                                assertThat(report.totalDuration()).isEqualTo(1420);
                                assertThat(report.bottleneck().operationName()).isEqualTo("database.query");
                                assertThat(report.bottleneck().duration()).isEqualTo(700);
                                assertThat(report.bottleneck().percentageOfTotal())
                                        .isCloseTo(49.2958, within(0.0001));
                                assertThat(report.performanceSpikes())
                                        .containsExactly(new TraceAnalysisReport.PerformanceSpike(
                                                "model.inference",
                                                600
                                        ));
                            });
                })
                .verifyComplete();
    }
}
