package com.svedentsov.qa.agent.git.domain;

import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.agent.git.tools.GitMetricsClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

/**
 * L2 Tool Agent для сбора метрик Pull Request'ов из Git.
 * Анализирует PR activity, review time, merge patterns.
 */
@Slf4j
@Component
@Toolbox(name = "GitMetricsTools", description = "Инструменты для сбора и анализа метрик Git репозиториев.")
@AgentMetadata(level = AgentLevel.L2, category = AgentCategory.INTEGRATIONS, tags = {"git", "metrics", "pull-requests", "code-review"})
@RequiredArgsConstructor
public class GitMetricsFetcherAgent implements ToolAgent {

    public static final String REPOSITORY_KEY = "repository";
    public static final String START_DATE_KEY = "startDate";
    public static final String END_DATE_KEY = "endDate";
    public static final String AUTHORS_KEY = "authors";

    private final GitMetricsClient gitMetricsClient;

    @Override
    public String getName() {
        return "git-metrics-fetcher";
    }

    @Override
    public String getDescription() {
        return "Собирает метрики Pull Request'ов из Git (время ревью, размер PR, частота коммитов).";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey(REPOSITORY_KEY);
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Map<String, Object> payload = context.payload();
        String repository = (String) payload.get(REPOSITORY_KEY);
        String startDateStr = (String) payload.get(START_DATE_KEY);
        String endDateStr = (String) payload.get(END_DATE_KEY);

        Instant startDate = startDateStr != null ? Instant.parse(startDateStr) : Instant.now().minus(Duration.ofDays(30));
        Instant endDate = endDateStr != null ? Instant.parse(endDateStr) : Instant.now();

        log.info("GitMetricsFetcherAgent: сбор метрик для репозитория {} за период {} - {}", repository, startDate, endDate);
        if (isDryRun(payload)) {
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.SUCCESS,
                    "Dry run: Git metrics request validated without calling a Git provider.",
                    Map.of(
                            "repository", repository,
                            "periodStart", startDate.toString(),
                            "periodEnd", endDate.toString(),
                            "dryRun", true,
                            "wouldFetchPullRequests", true
                    )
            ));
        }

        return gitMetricsClient.fetchMetrics(repository, startDate, endDate)
                .map(metrics -> {
                    String summary = String.format("Метрики PR для %s: создано %d PR, среднее время ревью %.1f часа, " +
                                    "средний размер %.0f строк, merge rate %.1f%%",
                            repository,
                            metrics.getTotalPRs(),
                            metrics.getAvgReviewTimeHours(),
                            metrics.getAvgPRSize(),
                            metrics.getMergeRate() * 100);

                    log.info(summary);

                    Map<String, Object> resultData = new java.util.HashMap<>();
                    resultData.put("repository", repository);
                    resultData.put("totalPRs", metrics.getTotalPRs());
                    resultData.put("mergedPRs", metrics.getMergedPRs());
                    resultData.put("openPRs", metrics.getOpenPRs());
                    resultData.put("closedPRs", metrics.getClosedPRs());
                    resultData.put("avgReviewTimeHours", metrics.getAvgReviewTimeHours());
                    resultData.put("avgPRSize", metrics.getAvgPRSize());
                    resultData.put("mergeRate", metrics.getMergeRate());
                    resultData.put("avgCommentsPerPR", metrics.getAvgCommentsPerPR());
                    resultData.put("periodStart", startDate.toString());
                    resultData.put("periodEnd", endDate.toString());

                    return new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            summary,
                            resultData
                    );
                })
                .onErrorResume(error -> {
                    log.error("Ошибка при сборе Git метрик: {}", error.getMessage());
                    return Mono.just(new AgentResult(
                            getName(),
                            AgentResult.Status.FAILURE,
                            "Ошибка при сборе Git метрик: " + error.getMessage(),
                            Map.of("error", error.getMessage())
                    ));
                });
    }

    private boolean isDryRun(Map<String, Object> payload) {
        Object value = payload.get("dryRun");
        return value instanceof Boolean bool ? bool : Boolean.parseBoolean(String.valueOf(value));
    }
}
