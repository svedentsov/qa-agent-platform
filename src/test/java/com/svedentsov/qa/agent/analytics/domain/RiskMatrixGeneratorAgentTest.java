package com.svedentsov.qa.agent.analytics.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.analytics.model.CodeQualityImpactReport;
import com.svedentsov.qa.agent.analytics.model.CustomerImpactAnalysis;
import com.svedentsov.qa.agent.analytics.model.CustomerImpactReport;
import com.svedentsov.qa.agent.analytics.model.FileQualityImpact;
import com.svedentsov.qa.agent.analytics.model.RiskMatrixReport;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Mono;
import reactor.util.function.Tuples;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RiskMatrixGeneratorAgentTest {

    @Mock
    private LlmClient llmClient;

    @Mock
    private PromptService promptService;

    private RiskMatrixGeneratorAgent agent;

    @BeforeEach
    void setUp() {
        agent = new RiskMatrixGeneratorAgent(
                new RiskScoringService(),
                llmClient,
                promptService,
                new ObjectMapper()
        );
    }

    @Test
    void shouldUseAggregatedHighestCustomerImpactWithoutPlaceholderPath() {
        when(promptService.renderAsync(eq("riskMatrixSummaryPrompt"), anyMap()))
                .thenReturn(Mono.just("summarize risk matrix"));
        when(llmClient.callChat(any(Prompt.class), eq(ModelCapability.BALANCED)))
                .thenReturn(Mono.just(Tuples.of("Итоговая сводка", new Prompt("summarize risk matrix"))));

        AgentContext context = new AgentContext(Map.of(
                "qualityImpactReport",
                new CodeQualityImpactReport(List.of(
                        new FileQualityImpact("src/main/java/A.java", null, 0, 4, 6, "A"),
                        new FileQualityImpact("src/main/java/B.java", null, 0, 2, 3, "B")
                )),
                "customerImpactReport",
                new CustomerImpactReport(List.of(
                        new CustomerImpactAnalysis("support", "UX", "low", "Minor friction", "Monitor"),
                        new CustomerImpactAnalysis("admins", "Release", "high", "Blocking release path", "Fix first")
                ))
        ));

        AgentResult result = agent.execute(context).block();

        assertThat(result).isNotNull();
        RiskMatrixReport report = (RiskMatrixReport) result.details().get("riskMatrixReport");
        assertThat(report.items()).hasSize(2);
        assertThat(report.items()).allSatisfy(item -> {
            assertThat(item.impactScore()).isEqualTo(5);
            assertThat(item.justification()).doesNotContainKey("TODO_EXTRACT_PATH");
            assertThat(item.justification().get("impact"))
                    .isInstanceOf(CustomerImpactAnalysis.class)
                    .extracting("severity")
                    .isEqualTo("high");
        });
    }
}
