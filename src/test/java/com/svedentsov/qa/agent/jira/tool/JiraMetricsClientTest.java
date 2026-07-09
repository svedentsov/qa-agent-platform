package com.svedentsov.qa.agent.jira.tool;

import com.svedentsov.qa.agent.jira.model.JiraMetricsReport;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class JiraMetricsClientTest {

    @Test
    void shouldReturnDeterministicLocalFixtureMetricsWithoutCredentials() {
        JiraMetricsClient client = new JiraMetricsClient(WebClient.builder());

        JiraMetricsReport report = client.fetchMetrics(
                "LOCAL",
                Instant.parse("2026-07-01T00:00:00Z"),
                Instant.parse("2026-07-08T00:00:00Z")
        ).block();

        assertThat(report).isNotNull();
        assertThat(client.resolveMetricsSource("LOCAL")).isEqualTo("local-fixture");
        assertThat(report.getTotalIssues()).isEqualTo(7);
        assertThat(report.getAvgCycleTimeDays()).isEqualTo(3.5);
        assertThat(report.getAvgLeadTimeDays()).isEqualTo(5.0);
        assertThat(report.getThroughputPerWeek()).isEqualTo(4);
        assertThat(report.getBugCount()).isEqualTo(2);
        assertThat(report.getIssuesByStatus()).containsEntry("Done", 4);
    }
}
