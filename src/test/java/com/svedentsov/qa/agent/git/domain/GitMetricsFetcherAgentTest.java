package com.svedentsov.qa.agent.git.domain;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.git.model.GitMetricsReport;
import com.svedentsov.qa.agent.git.tools.GitMetricsClient;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GitMetricsFetcherAgentTest {

    @Test
    void visibleSummaryExposesLocalGitSourceAndMetricTotals() {
        GitMetricsClient client = mock(GitMetricsClient.class);
        when(client.fetchMetrics(eq("."), any(Instant.class), any(Instant.class)))
                .thenReturn(Mono.just(GitMetricsReport.builder()
                        .totalPRs(3)
                        .mergedPRs(3)
                        .openPRs(0)
                        .avgReviewTimeHours(0)
                        .avgPRSize(42)
                        .mergeRate(1)
                        .avgCommentsPerPR(0)
                        .build()));
        GitMetricsFetcherAgent agent = new GitMetricsFetcherAgent(client);

        AgentResult result = agent.execute(new AgentContext(Map.of(
                "repository", ".",
                "startDate", "2026-07-01T00:00:00Z",
                "endDate", "2026-07-09T00:00:00Z",
                "dryRun", false
        ))).block();

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
        assertThat(result.summary())
                .contains("source=local-git")
                .contains("metricModel=local commits as integrated changes")
                .contains("totalPRs=3")
                .contains("mergedPRs=3");
        assertThat(result.details())
                .containsEntry("source", "local-git")
                .containsEntry("metricModel", "local commits as integrated changes")
                .containsEntry("totalPRs", 3);
    }
}
