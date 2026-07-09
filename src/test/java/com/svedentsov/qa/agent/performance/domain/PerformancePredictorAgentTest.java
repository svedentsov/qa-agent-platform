package com.svedentsov.qa.agent.performance.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.analytics.domain.HistoricalDefectService;
import com.svedentsov.qa.agent.git.tools.GitApiClient;
import com.svedentsov.qa.agent.performance.model.PerformanceImpactReport;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.model.codeanalysis.CodeMetrics;
import com.svedentsov.qa.shared.prompts.PromptService;
import com.svedentsov.qa.shared.tool.codeanalysis.StaticCodeAnalyzerService;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import reactor.util.function.Tuples;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PerformancePredictorAgentTest {

    @Mock
    private GitApiClient gitApiClient;

    @Mock
    private StaticCodeAnalyzerService staticAnalyzer;

    @Mock
    private HistoricalDefectService historicalDefectService;

    @Mock
    private LlmClient llmClient;

    @Mock
    private PromptService promptService;

    @Test
    void fallsBackWhenLlmReturnsPlainText() {
        ObjectMapper objectMapper = new ObjectMapper();
        PerformancePredictorAgent agent = new PerformancePredictorAgent(
                gitApiClient,
                staticAnalyzer,
                historicalDefectService,
                llmClient,
                promptService,
                objectMapper,
                new JsonExtractorUtil(objectMapper)
        );
        String filePath = "src/main/java/com/acme/PaymentService.java";
        String code = "class PaymentService { void pay() {} }";

        when(gitApiClient.getFileContent(filePath, "HEAD")).thenReturn(Mono.just(code));
        when(staticAnalyzer.analyze(code)).thenReturn(new CodeMetrics(20, 500, 900));
        when(historicalDefectService.getFailureCountsByClass(90)).thenReturn(Map.of(filePath, 1L));
        when(promptService.renderAsync(eq("performancePredictor"), anyMap())).thenReturn(Mono.just("prompt"));
        when(llmClient.callChat(any(Prompt.class), eq(ModelCapability.BALANCED), eq(true)))
                .thenReturn(Mono.just(Tuples.of("Latency may increase.", new Prompt("prompt"))));

        StepVerifier.create(agent.execute(new AgentContext(Map.of(
                        "changedFiles", List.of(filePath),
                        "newRef", "HEAD"
                ))))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
                    assertThat(result.summary())
                            .contains("predictions=1")
                            .contains("firstFilePath=" + filePath)
                            .contains("firstRiskLevel=")
                            .contains("firstPredictedLatencyIncrease=");
                    PerformanceImpactReport report = (PerformanceImpactReport) result.details().get("performanceImpactReport");
                    assertThat(report.predictions()).hasSize(1);
                    assertThat(report.predictions().getFirst().filePath()).isEqualTo(filePath);
                    assertThat(report.predictions().getFirst().justification()).contains("Fallback prediction");
                })
                .verifyComplete();
    }

    @Test
    void fallsBackWhenLlmCallFails() {
        ObjectMapper objectMapper = new ObjectMapper();
        PerformancePredictorAgent agent = new PerformancePredictorAgent(
                gitApiClient,
                staticAnalyzer,
                historicalDefectService,
                llmClient,
                promptService,
                objectMapper,
                new JsonExtractorUtil(objectMapper)
        );
        String filePath = "src/main/java/com/acme/PaymentService.java";
        String code = "class PaymentService { void pay() {} }";

        when(gitApiClient.getFileContent(filePath, "HEAD")).thenReturn(Mono.just(code));
        when(staticAnalyzer.analyze(code)).thenReturn(new CodeMetrics(12, 200, 400));
        when(historicalDefectService.getFailureCountsByClass(90)).thenReturn(Map.of());
        when(promptService.renderAsync(eq("performancePredictor"), anyMap())).thenReturn(Mono.just("prompt"));
        when(llmClient.callChat(any(Prompt.class), eq(ModelCapability.BALANCED), eq(true)))
                .thenReturn(Mono.error(new RuntimeException("provider timeout")));

        StepVerifier.create(agent.execute(new AgentContext(Map.of(
                        "changedFiles", List.of(filePath),
                        "newRef", "HEAD"
                ))))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
                    assertThat(result.summary())
                            .contains("predictions=1")
                            .contains("firstFilePath=" + filePath)
                            .contains("firstRiskLevel=")
                            .contains("firstPredictedLatencyIncrease=");
                    PerformanceImpactReport report = (PerformanceImpactReport) result.details().get("performanceImpactReport");
                    assertThat(report.predictions()).hasSize(1);
                    assertThat(report.predictions().getFirst().justification()).contains("Fallback prediction");
                })
                .verifyComplete();
    }
}
