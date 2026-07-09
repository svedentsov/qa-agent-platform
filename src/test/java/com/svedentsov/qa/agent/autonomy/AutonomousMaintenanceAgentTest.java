package com.svedentsov.qa.agent.autonomy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.orchestration.model.ComputableGraph;
import com.svedentsov.qa.optimization.ProjectHealthAggregatorService;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Mono;
import reactor.util.function.Tuples;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AutonomousMaintenanceAgentTest {

    @Test
    @SuppressWarnings("unchecked")
    void shouldFallbackToHealthReportTicketsWhenLlmReturnsInvalidJson() {
        ProjectHealthAggregatorService healthAggregatorService = mock(ProjectHealthAggregatorService.class);
        AgentPipelineExecutionService orchestratorService = mock(AgentPipelineExecutionService.class);
        LlmClient llmClient = mock(LlmClient.class);
        PromptService promptService = mock(PromptService.class);
        ObjectMapper objectMapper = new ObjectMapper();
        AutonomousMaintenanceAgent agent = new AutonomousMaintenanceAgent(
                healthAggregatorService,
                orchestratorService,
                llmClient,
                promptService,
                objectMapper,
                new JsonExtractorUtil(objectMapper)
        );

        when(healthAggregatorService.aggregateHealthReports(any(AgentContext.class)))
                .thenReturn(CompletableFuture.completedFuture(Map.of(
                        "testDebtReport", Map.of(
                                "source", "unit-test",
                                "items", List.of(Map.of(
                                        "type", "MISSING_COVERAGE",
                                        "severity", "HIGH",
                                        "component", "payment-callbacks",
                                        "rationale", "No regression coverage for duplicate callback delivery."
                                ))
                        ),
                        "bugPatternReport", Map.of(
                                "source", "unit-test",
                                "patterns", List.of(Map.of(
                                        "type", "WEBHOOK_DUPLICATE_DELIVERY",
                                        "severity", "HIGH",
                                        "component", "refund-webhook",
                                        "rationale", "Webhook retry creates duplicate refund states."
                                ))
                        )
                )));
        when(promptService.renderAsync(anyString(), anyMap())).thenReturn(Mono.just("prompt"));
        when(llmClient.callChat(any(Prompt.class), eq(ModelCapability.BALANCED), eq(true)))
                .thenReturn(Mono.just(Tuples.of("not-json", new Prompt("prompt"))));
        when(orchestratorService.runGraph(any(ComputableGraph.class), any(AgentContext.class)))
                .thenReturn(Mono.just(List.of(
                        new AgentResult(
                                "jira-ticket-creator",
                                AgentResult.Status.SUCCESS,
                                "Jira ticket created: source=local-outbox, issueKey=QA-111111",
                                Map.of("source", "local-outbox", "issueKey", "QA-111111")
                        ),
                        new AgentResult(
                                "jira-ticket-creator",
                                AgentResult.Status.SUCCESS,
                                "Jira ticket created: source=local-outbox, issueKey=QA-222222",
                                Map.of("source", "local-outbox", "issueKey", "QA-222222")
                        )
                )));

        AgentResult result = agent.execute(new AgentContext(Map.of(
                "project", "QA",
                "dryRun", false
        ))).block();

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
        assertThat(result.summary())
                .contains("triageSource=health-report-fallback")
                .contains("requestedTickets=2")
                .contains("QA-111111")
                .contains("QA-222222");
        assertThat(result.details())
                .containsEntry("triageSource", "health-report-fallback")
                .containsEntry("createdIssueKeys", List.of("QA-111111", "QA-222222"));

        ArgumentCaptor<ComputableGraph> graphCaptor = ArgumentCaptor.forClass(ComputableGraph.class);
        verify(orchestratorService).runGraph(graphCaptor.capture(), any(AgentContext.class));
        ComputableGraph graph = graphCaptor.getValue();
        assertThat(graph.nodes()).hasSize(2);
        assertThat(graph.nodes().getFirst().agentName()).isEqualTo("jira-ticket-creator");
        assertThat(graph.nodes().getFirst().arguments())
                .containsEntry("project", "QA")
                .containsEntry("issueType", "Task");
        assertThat((List<String>) graph.nodes().getFirst().arguments().get("labels"))
                .contains("technical-debt", "qa", "autonomous-maintenance");
    }
}
