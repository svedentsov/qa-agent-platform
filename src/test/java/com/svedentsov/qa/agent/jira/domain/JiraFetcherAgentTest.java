package com.svedentsov.qa.agent.jira.domain;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.config.JiraProperties;
import com.svedentsov.qa.agent.jira.tool.JiraApiClient;
import com.svedentsov.qa.shared.resilience.ResilientExternalClient;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class JiraFetcherAgentTest {

    @Test
    void shouldFetchLocalFixtureIssueInNonDryRunMode() {
        JiraApiClient client = new JiraApiClient(
                WebClient.builder(),
                new JiraProperties("https://your-domain.atlassian.net", "user@example.com", "", "rollback"),
                mock(ResilientExternalClient.class)
        );
        JiraFetcherAgent agent = new JiraFetcherAgent(client);

        AgentResult result = agent.execute(new AgentContext(Map.of(
                JiraFetcherAgent.JIRA_ISSUE_KEY, "LOCAL-42",
                "dryRun", false
        ))).block();

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
        assertThat(result.summary())
                .contains("source=local-fixture")
                .contains("issueKey=LOCAL-42")
                .contains("issueStatus=In Progress")
                .contains("issueType=Bug");
        assertThat(result.details())
                .containsEntry("source", "local-fixture")
                .containsEntry("jiraIssueKey", "LOCAL-42")
                .containsEntry("issueStatus", "In Progress")
                .containsEntry("issueType", "Bug");
    }
}
