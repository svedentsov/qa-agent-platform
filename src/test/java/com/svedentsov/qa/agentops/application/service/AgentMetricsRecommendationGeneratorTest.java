package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.AgentMetricsDashboardResponse;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class AgentMetricsRecommendationGeneratorTest {

    private final AgentMetricsRecommendationGenerator generator = new AgentMetricsRecommendationGenerator();

    @Test
    void shouldReturnStoredActionsOnlyAndDeduplicate() {
        AgentMetricsDashboardResponse.RecommendedActionDto duplicateStoredAction = AgentMetricsDashboardResponse.RecommendedActionDto.builder()
                .title("Проверить обработку ошибок уровня L2")
                .description("Сохраненная рекомендация из agentops_recommendations.")
                .priority("high")
                .status("open")
                .agentLevel("L2")
                .metricCode("failure_count")
                .build();

        List<AgentMetricsDashboardResponse.RecommendedActionDto> actions = generator.mergeStoredActions(List.of(duplicateStoredAction));

        assertEquals(1, actions.size());
        assertEquals("Проверить обработку ошибок уровня L2", actions.getFirst().title());
        assertEquals("high", actions.getFirst().priority());
        assertFalse(actions.getFirst().description().contains("Рост сбоев"));
    }

    @Test
    void shouldBuildActionPlanSummary() {
        AgentMetricsDashboardResponse.ActionPlanSummaryDto summary = generator.actionPlanSummary(
                List.of(
                        AgentMetricsDashboardResponse.RecommendedActionDto.builder().title("Action 1").status("open").build(),
                        AgentMetricsDashboardResponse.RecommendedActionDto.builder().title("Action 2").status("in_progress").build(),
                        AgentMetricsDashboardResponse.RecommendedActionDto.builder().title("Action 3").status("done").build(),
                        AgentMetricsDashboardResponse.RecommendedActionDto.builder().title("Action 4").status("dismissed").build()
                ),
                "/agentops/metrics-hub"
        );

        assertEquals(4, summary.totalActions());
        assertEquals(1, summary.openActions());
        assertEquals(1, summary.inProgressActions());
        assertEquals(1, summary.completedActions());
        assertEquals(1, summary.dismissedActions());
        assertEquals(0, BigDecimal.valueOf(50).compareTo(summary.completionPercent()));
        assertEquals("in_progress", summary.status());
        assertEquals("/agentops/metrics-hub", summary.url());
    }
}
