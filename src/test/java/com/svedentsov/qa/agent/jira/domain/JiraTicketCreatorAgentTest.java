package com.svedentsov.qa.agent.jira.domain;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.jira.tool.JiraApiClient;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class JiraTicketCreatorAgentTest {

    private final JiraApiClient jiraApiClient = mock(JiraApiClient.class);
    private final JiraTicketCreatorAgent agent = new JiraTicketCreatorAgent(jiraApiClient);

    @Test
    void shouldValidateDryRunWithoutCallingJira() {
        AgentResult result = agent.execute(new AgentContext(Map.of(
                "title", "Dry-run security regression ticket",
                "description", "Create Jira issue after agent chat finding",
                "dryRun", true
        ))).block();

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
        assertThat(result.summary()).contains("Dry run");
        assertThat(result.details()).containsEntry("dryRun", true);
        assertThat(result.details()).doesNotContainKey("issueKey");
        verifyNoInteractions(jiraApiClient);
    }

    @Test
    void shouldCreateLocalOutboxIssueInNonDryRunMode() {
        when(jiraApiClient.resolveCreationSource("QA")).thenReturn("local-outbox");
        when(jiraApiClient.createIssue(
                eq("QA"),
                eq("Fix contradictory requirement"),
                eq("Create a tracked task from agent chat"),
                eq("Bug"),
                eq(List.of("qa-platform", "agent-chat"))
        )).thenReturn(Mono.just(new JiraApiClient.JiraCreatedIssue(
                "local-jira-123",
                "QA-100123",
                "local://jira/outbox/QA-100123",
                "local-outbox"
        )));

        AgentResult result = agent.execute(new AgentContext(Map.of(
                "project", "QA",
                "title", "Fix contradictory requirement",
                "description", "Create a tracked task from agent chat",
                "issueType", "Bug",
                "labels", "qa-platform, agent-chat"
        ))).block();

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
        assertThat(result.summary())
                .contains("source=local-outbox")
                .contains("issueKey=QA-100123")
                .contains("project=QA")
                .contains("issueType=Bug");
        assertThat(result.details())
                .containsEntry("source", "local-outbox")
                .containsEntry("issueKey", "QA-100123")
                .containsEntry("projectKey", "QA")
                .containsEntry("issueType", "Bug")
                .containsEntry("title", "Fix contradictory requirement");
        assertThat(result.details().get("labels")).isEqualTo(List.of("qa-platform", "agent-chat"));

        verify(jiraApiClient).resolveCreationSource("QA");
        verify(jiraApiClient).createIssue(
                "QA",
                "Fix contradictory requirement",
                "Create a tracked task from agent chat",
                "Bug",
                List.of("qa-platform", "agent-chat")
        );
    }
}
