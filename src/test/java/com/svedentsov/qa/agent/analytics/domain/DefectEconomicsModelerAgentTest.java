package com.svedentsov.qa.agent.analytics.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.analytics.model.DefectEconomicReport;
import com.svedentsov.qa.agent.git.tools.GitApiClient;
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

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DefectEconomicsModelerAgentTest {

    @Mock
    private GitApiClient gitApiClient;

    @Mock
    private StaticCodeAnalyzerService staticAnalyzer;

    @Mock
    private HistoricalDefectService historicalDefectService;

    @Mock
    private CostEstimationService costService;

    @Mock
    private LlmClient llmClient;

    @Mock
    private PromptService promptService;

    @Test
    void fallsBackToDeterministicEstimateWhenLlmReturnsPlainText() {
        ObjectMapper objectMapper = new ObjectMapper();
        DefectEconomicsModelerAgent agent = new DefectEconomicsModelerAgent(
                gitApiClient,
                staticAnalyzer,
                historicalDefectService,
                costService,
                llmClient,
                promptService,
                objectMapper,
                new JsonExtractorUtil(objectMapper)
        );
        String filePath = "src/main/java/com/acme/CheckoutService.java";
        String content = "class CheckoutService { void pay() {} }";

        when(gitApiClient.getFileContent(filePath, "HEAD")).thenReturn(Mono.just(content));
        when(staticAnalyzer.analyze(content)).thenReturn(new CodeMetrics(18, 120, 640));
        when(historicalDefectService.getFailureCountsByClass(90)).thenReturn(Map.of(filePath, 3L));
        when(promptService.renderAsync(eq("defectEconomicsPrompt"), anyMap())).thenReturn(Mono.just("prompt"));
        when(llmClient.callChat(any(Prompt.class), eq(ModelCapability.BALANCED), eq(true)))
                .thenReturn(Mono.just(Tuples.of("Potential economic impacts include support cost and churn.", new Prompt("prompt"))));
        when(costService.calculateRemediationCost(anyInt())).thenAnswer(invocation -> invocation.<Integer>getArgument(0) * 100.0);
        when(costService.calculateInactionCost(anyInt())).thenAnswer(invocation -> invocation.<Integer>getArgument(0) * 50.0);

        StepVerifier.create(agent.execute(new AgentContext(Map.of("filePath", filePath, "ref", "HEAD"))))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
                    DefectEconomicReport report = (DefectEconomicReport) result.details().get("economicReport");
                    assertThat(report.subject()).isEqualTo(filePath);
                    assertThat(report.summary()).contains("Fallback economic estimate");
                    assertThat(report.assessmentDetails().estimatedDevHoursToFix()).isPositive();
                    assertThat(report.assessmentDetails().estimatedSupportTicketsPerMonth()).isGreaterThanOrEqualTo(3);
                    assertThat(report.costOfRemediation()).isGreaterThan(0.0);
                    assertThat(report.costOfInactionPerMonth()).isGreaterThan(0.0);
                })
                .verifyComplete();
    }
}
