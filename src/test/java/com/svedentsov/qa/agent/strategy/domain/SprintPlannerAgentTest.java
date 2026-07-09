package com.svedentsov.qa.agent.strategy.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.strategy.model.SprintPlan;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SprintPlannerAgentTest {

    @Mock
    private LlmClient llmClient;

    @Mock
    private PromptService promptService;

    private SprintPlannerAgent agent;

    @BeforeEach
    void setUp() {
        ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
        agent = new SprintPlannerAgent(
                llmClient,
                promptService,
                objectMapper,
                new JsonExtractorUtil(objectMapper)
        );
    }

    @Test
    void convertsClusterInputAndRejectsContradictoryNoCriticalPlan() {
        when(promptService.renderAsync(eq("sprintPlannerPrompt"), anyMap()))
                .thenReturn(Mono.just("plan sprint"));
        when(llmClient.callChat(any(Prompt.class), eq(ModelCapability.BALANCED), eq(true)))
                .thenReturn(Mono.just(Tuples.of("""
                        {
                          "sprintGoal": "No critical bugs identified; maintain current stability.",
                          "sprintBacklog": []
                        }
                        """, new Prompt("plan sprint"))));

        AgentResult result = agent.execute(new AgentContext(Map.of(
                "bugPatternReport", Map.of(
                        "summary", "Payment callback failures dominate production defects",
                        "clusters", List.of(
                                Map.of("name", "3ds-callback", "count", 5, "severity", "high"),
                                Map.of("name", "refund-webhook", "count", 2, "severity", "medium")
                        ),
                        "recommendedFocus", List.of("callback idempotency", "refund webhook tests")
                )
        ))).block();

        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
        assertThat(result.summary())
                .contains("sprintGoal=Reduce the highest severity defect clusters before new feature work.")
                .contains("taskCount=1")
                .contains("3ds-callback")
                .contains("priority=High");

        SprintPlan plan = (SprintPlan) result.details().get("sprintPlan");
        assertThat(plan.sprintBacklog())
                .hasSize(1)
                .first()
                .satisfies(task -> {
                    assertThat(task.title()).contains("3ds-callback");
                    assertThat(task.description()).contains("Occurrences: 5");
                    assertThat(task.priority()).isEqualTo("High");
                });

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> variablesCaptor = ArgumentCaptor.forClass(Map.class);
        verify(promptService).renderAsync(eq("sprintPlannerPrompt"), variablesCaptor.capture());
        assertThat(String.valueOf(variablesCaptor.getValue().get("bug_pattern_report_json")))
                .contains("\"patterns\"")
                .contains("3ds-callback")
                .contains("\"severity\" : \"high\"");
    }
}
