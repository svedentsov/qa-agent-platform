package com.svedentsov.qa.agent.analytics.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.integrations.domain.SlackNotifierAgent;
import com.svedentsov.qa.agent.orchestration.model.ComputableGraph;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CanaryDecisionOrchestratorAgentTest {

    @Mock
    private AgentPipelineExecutionService orchestratorService;

    private CanaryDecisionOrchestratorAgent agent;

    @BeforeEach
    void setUp() {
        agent = new CanaryDecisionOrchestratorAgent(
                orchestratorService,
                new ObjectMapper().findAndRegisterModules()
        );
    }

    @Test
    void liveNoGoBuildsExecutableRollbackAndNotificationGraph() {
        when(orchestratorService.runGraph(any(ComputableGraph.class), any(AgentContext.class)))
                .thenReturn(Mono.just(List.of(
                        new AgentResult("deployment-rollback", AgentResult.Status.SUCCESS,
                                "Rollback job triggered",
                                Map.of("ciResponse", "Local CI job queued: source=local-outbox")),
                        new AgentResult("slack-notifier", AgentResult.Status.SUCCESS,
                                "Slack notification delivered",
                                Map.of("messageId", "local-slack-123"))
                )));

        AgentResult result = agent.execute(new AgentContext(Map.of(
                "canaryReport", Map.of(
                        "decision", "NO_GO",
                        "summary", "Russian smoke: payment-service canary degraded error rate."
                ),
                "decisionPolicy", "Rollback on NO_GO and notify the release channel.",
                "culpritCommitSha", "abc123",
                "notifyChannel", "#qa-dev-canary",
                "dryRun", false
        ))).block();

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
        assertThat(result.summary())
                .contains("decision=NO_GO")
                .contains("deployment-rollback")
                .contains("slack-notifier")
                .contains("local-slack-123");

        ArgumentCaptor<ComputableGraph> graphCaptor = ArgumentCaptor.forClass(ComputableGraph.class);
        verify(orchestratorService).runGraph(graphCaptor.capture(), any(AgentContext.class));
        ComputableGraph graph = graphCaptor.getValue();
        assertThat(graph.nodes()).hasSize(2);
        assertThat(graph.nodes().get(0).id()).isEqualTo("rollback_canary_release");
        assertThat(graph.nodes().get(0).agentName()).isEqualTo("deployment-rollback");
        assertThat(graph.nodes().get(0).arguments()).containsEntry("culpritCommitSha", "abc123");
        assertThat(graph.nodes().get(1).id()).isEqualTo("notify_release_team");
        assertThat(graph.nodes().get(1).agentName()).isEqualTo("slack-notifier");
        assertThat(graph.nodes().get(1).dependencies()).containsExactly("rollback_canary_release");
        assertThat(graph.nodes().get(1).arguments())
                .containsEntry(SlackNotifierAgent.USER_ID_KEY, "LOCAL-CANARY-DECISION")
                .containsEntry(SlackNotifierAgent.CHANNEL_KEY, "#qa-dev-canary")
                .containsKey(SlackNotifierAgent.MESSAGE_KEY);
    }

    @Test
    void dryRunReturnsValidPlanWithoutInvokingWorkflow() {
        AgentResult result = agent.execute(new AgentContext(Map.of(
                "canaryReport", Map.of(
                        "status", "NO_GO",
                        "summary", "Errors increased."
                ),
                "policy", "Rollback if error metrics get worse.",
                "dryRun", true
        ))).block();

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
        assertThat(result.summary()).contains("dry run").contains("NO_GO");
        assertThat(result.details()).containsEntry("dryRun", true);
        assertThat((List<?>) result.details().get("plannedActions")).hasSize(2);
        verifyNoInteractions(orchestratorService);
    }

    @Test
    void goDecisionContinuesMonitoringWithoutWorkflow() {
        AgentResult result = agent.execute(new AgentContext(Map.of(
                "canaryReport", Map.of(
                        "decision", "GO",
                        "summary", "Canary metrics are healthy."
                ),
                "decisionPolicy", "Promote only after separate approval."
        ))).block();

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
        assertThat(result.summary()).contains("decision=GO").contains("monitoring");
        assertThat(result.details()).containsEntry("plannedActions", List.of());
        verifyNoInteractions(orchestratorService);
    }
}
