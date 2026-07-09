package com.svedentsov.qa.agent.jira.domain;

import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.agent.jira.tool.JiraMetricsClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * L2 Tool Agent для сбора метрик жизненного цикла задач (Cycle Time) из Jira.
 */
@Slf4j
@Component
@Toolbox(name = "JiraMetricsTools", description = "Инструменты для сбора и анализа метрик Jira.")
@AgentMetadata(level = AgentLevel.L2, category = AgentCategory.INTEGRATIONS, tags = {"jira", "metrics", "cycle-time", "lead-time"})
@RequiredArgsConstructor
public class JiraMetricsFetcherAgent implements ToolAgent {

    public static final String PROJECT_KEY = "project";
    public static final String START_DATE_KEY = "startDate";
    public static final String END_DATE_KEY = "endDate";
    public static final String ISSUE_TYPES_KEY = "issueTypes";

    private final JiraMetricsClient jiraMetricsClient;

    @Override
    public String getName() {
        return "jira-metrics-fetcher";
    }

    @Override
    public String getDescription() {
        return "Собирает метрики жизненного цикла задач (Cycle Time) из Jira.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey(PROJECT_KEY);
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Map<String, Object> payload = context.payload();
        String project = (String) payload.get(PROJECT_KEY);
        String startDateStr = (String) payload.get(START_DATE_KEY);
        String endDateStr = (String) payload.get(END_DATE_KEY);

        Instant startDate = startDateStr != null ? Instant.parse(startDateStr) : Instant.now().minus(Duration.ofDays(30));
        Instant endDate = endDateStr != null ? Instant.parse(endDateStr) : Instant.now();

        log.info("JiraMetricsFetcherAgent: сбор метрик для проекта {} за период {} - {}", project, startDate, endDate);
        if (isDryRun(payload)) {
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.SUCCESS,
                    "Dry run: Jira metrics request validated without calling Jira.",
                    Map.of(
                            "project", project,
                            "periodStart", startDate.toString(),
                            "periodEnd", endDate.toString(),
                            "dryRun", true,
                            "wouldFetchIssues", true
                    )
            ));
        }

        String source = jiraMetricsClient.resolveMetricsSource(project);
        return jiraMetricsClient.fetchMetrics(project, startDate, endDate)
                .map(metrics -> {
                    String summary = String.format(Locale.ROOT, "Jira metrics fetched: source=%s, project=%s, totalIssues=%d, avgCycleTimeDays=%.1f, " +
                                    "avgLeadTimeDays=%.1f, throughputPerWeek=%d, bugCount=%d",
                            source,
                            project,
                            metrics.getTotalIssues(),
                            metrics.getAvgCycleTimeDays(),
                            metrics.getAvgLeadTimeDays(),
                            metrics.getThroughputPerWeek(),
                            metrics.getBugCount());

                    log.info(summary);

                    Map<String, Object> details = new LinkedHashMap<>();
                    details.put("source", source);
                    details.put("project", project);
                    details.put("totalIssues", metrics.getTotalIssues());
                    details.put("avgCycleTimeDays", metrics.getAvgCycleTimeDays());
                    details.put("avgLeadTimeDays", metrics.getAvgLeadTimeDays());
                    details.put("throughputPerWeek", metrics.getThroughputPerWeek());
                    details.put("bugCount", metrics.getBugCount());
                    details.put("avgTimeInStatus", metrics.getAvgTimeInStatus());
                    details.put("issuesByType", metrics.getIssuesByType());
                    details.put("issuesByPriority", metrics.getIssuesByPriority());
                    details.put("issuesByStatus", metrics.getIssuesByStatus());
                    details.put("periodStart", startDate.toString());
                    details.put("periodEnd", endDate.toString());

                    return new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            summary,
                            details
                    );
                })
                .onErrorResume(error -> {
                    log.error("Ошибка при сборе Jira метрик: {}", error.getMessage());
                    return Mono.just(new AgentResult(
                            getName(),
                            AgentResult.Status.FAILURE,
                            "Ошибка при сборе Jira метрик: " + error.getMessage(),
                            Map.of("error", error.getMessage())
                    ));
                });
    }

    private boolean isDryRun(Map<String, Object> payload) {
        Object value = payload.get("dryRun");
        return value instanceof Boolean bool ? bool : Boolean.parseBoolean(String.valueOf(value));
    }
}
