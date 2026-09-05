package com.svedentsov.qa.agent.jira.tool;

import com.svedentsov.qa.agent.config.JiraProperties;
import com.svedentsov.qa.agent.jira.tool.dto.JiraIssueDto;
import com.svedentsov.qa.shared.resilience.ResilientExternalClient;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class JiraApiClientTest {

    @Test
    void shouldReturnLocalFixtureIssueWithoutCallingExternalClient() {
        ResilientExternalClient resilientExternalClient = mock(ResilientExternalClient.class);
        JiraApiClient client = new JiraApiClient(
                WebClient.builder(),
                new JiraProperties("https://your-domain.atlassian.net", "user@example.com", "", "rollback"),
                resilientExternalClient
        );

        JiraIssueDto issue = client.getIssueDetails("LOCAL-42").block();

        assertThat(issue).isNotNull();
        assertThat(issue.key()).isEqualTo("LOCAL-42");
        assertThat(issue.fields().summary()).contains("Local Jira fixture");
        assertThat(issue.fields().status().name()).isEqualTo("In Progress");
        assertThat(client.resolveIssueSource("LOCAL-42")).isEqualTo("local-fixture");
        verifyNoInteractions(resilientExternalClient);
    }

    @Test
    void shouldCreateLocalOutboxIssueWithoutCallingExternalClient() {
        ResilientExternalClient resilientExternalClient = mock(ResilientExternalClient.class);
        JiraApiClient client = new JiraApiClient(
                WebClient.builder(),
                new JiraProperties("https://your-domain.atlassian.net", "user@example.com", "", "rollback"),
                resilientExternalClient
        );

        JiraApiClient.JiraCreatedIssue issue = client.createIssue(
                "QA",
                "Agent chat regression",
                "Create a tracked Jira task from the agent runtime",
                "Bug",
                List.of("qa-platform", "agent-chat")
        ).block();

        assertThat(issue).isNotNull();
        assertThat(issue.key()).startsWith("QA-");
        assertThat(issue.id()).startsWith("local-jira-");
        assertThat(issue.self()).startsWith("local://jira/outbox/QA-");
        assertThat(issue.source()).isEqualTo("local-outbox");
        assertThat(client.resolveCreationSource("QA")).isEqualTo("local-outbox");
        verifyNoInteractions(resilientExternalClient);
    }
}
