package com.svedentsov.qa.agent.incidentresponse.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.orchestration.model.ComputableGraph;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class IncidentCommanderAgentTest {

    @Test
    void shouldRunDeterministicIncidentWorkflowThroughJiraAndSlack() {
        AgentPipelineExecutionService pipelineExecutionService = mock(AgentPipelineExecutionService.class);
        IncidentCommanderAgent agent = new IncidentCommanderAgent(pipelineExecutionService, new ObjectMapper());

        when(pipelineExecutionService.runGraph(any(ComputableGraph.class), any(AgentContext.class)))
                .thenReturn(Mono.just(List.of(
                        new AgentResult(
                                "jira-ticket-creator",
                                AgentResult.Status.SUCCESS,
                                "Jira ticket created: source=local-outbox, issueKey=QA-777777",
                                Map.of("source", "local-outbox", "issueKey", "QA-777777")
                        ),
                        new AgentResult(
                                "slack-notifier",
                                AgentResult.Status.SUCCESS,
                                "Slack notification delivered: source=local-outbox, messageId=local-slack-incident",
                                Map.of("source", "local-outbox", "messageId", "local-slack-incident")
                        )
                )));

        AgentResult result = agent.execute(new AgentContext(Map.of(
                "project", "QA",
                "dryRun", false,
                "incidentReport", Map.of(
                        "summary", "Payment API returns HTTP 500",
                        "probableCause", "New callback parser deployment",
                        "recentDeployments", List.of("payment-service-2026.07.09"),
                        "recommendations", List.of("Rollback payment-service", "Create P1 Jira")
                )
        ))).block();

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
        assertThat(result.summary())
                .contains("issueKeys=[QA-777777]")
                .contains("messageIds=[local-slack-incident]");
        assertThat(result.details())
                .containsEntry("issueKeys", List.of("QA-777777"))
                .containsEntry("messageIds", List.of("local-slack-incident"));

        ArgumentCaptor<ComputableGraph> graphCaptor = ArgumentCaptor.forClass(ComputableGraph.class);
        verify(pipelineExecutionService).runGraph(graphCaptor.capture(), any(AgentContext.class));
        ComputableGraph graph = graphCaptor.getValue();
        assertThat(graph.nodes()).hasSize(2);
        assertThat(graph.nodes().get(0).agentName()).isEqualTo("jira-ticket-creator");
        assertThat(graph.nodes().get(0).arguments())
                .containsEntry("project", "QA")
                .containsEntry("issueType", "Bug")
                .containsEntry("priority", "Highest");
        assertThat(graph.nodes().get(1).agentName()).isEqualTo("slack-notifier");
        assertThat(graph.nodes().get(1).arguments())
                .containsEntry("channel", "#qa-dev-incidents")
                .containsEntry("userId", "LOCAL-INCIDENT-COMMANDER");
    }
}
