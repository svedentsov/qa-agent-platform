package com.svedentsov.qa.agent.jira.domain;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.jira.tool.JiraMetricsClient;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class JiraMetricsFetcherAgentTest {

    @Test
    void shouldExposeLocalFixtureMetricsInVisibleSummary() {
        JiraMetricsFetcherAgent agent = new JiraMetricsFetcherAgent(new JiraMetricsClient(WebClient.builder()));

        AgentResult result = agent.execute(new AgentContext(Map.of(
                JiraMetricsFetcherAgent.PROJECT_KEY, "LOCAL",
                JiraMetricsFetcherAgent.START_DATE_KEY, "2026-07-01T00:00:00Z",
                JiraMetricsFetcherAgent.END_DATE_KEY, "2026-07-08T00:00:00Z",
                "dryRun", false
        ))).block();

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
        assertThat(result.summary())
                .contains("source=local-fixture")
                .contains("project=LOCAL")
                .contains("totalIssues=7")
                .contains("avgCycleTimeDays=3.5")
                .contains("throughputPerWeek=4")
                .contains("bugCount=2");
        assertThat(result.details())
                .containsEntry("source", "local-fixture")
                .containsEntry("project", "LOCAL")
                .containsEntry("totalIssues", 7)
                .containsEntry("bugCount", 2);
    }
}
