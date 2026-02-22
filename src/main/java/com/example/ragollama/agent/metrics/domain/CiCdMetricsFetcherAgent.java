package com.example.ragollama.agent.metrics.domain;

import com.example.ragollama.agent.*;
import com.example.ragollama.agent.metrics.model.DoraMetrics;
import com.example.ragollama.agent.metrics.model.PipelineMetrics;
import com.example.ragollama.agent.metrics.tools.CiCdApiClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

/**
 * L2 Tool Agent для сбора DORA метрик из CI/CD системы.
 * Измеряет ключевые метрики эффективности разработки.
 */
@Slf4j
@Component
@Toolbox(name = "CiCdMetricsTools", description = "Инструменты для сбора и анализа метрик CI/CD и DORA.")
@AgentMetadata(level = AgentLevel.L2, category = AgentCategory.ANALYTICS, tags = {"dora", "ci-cd", "metrics", "devops"})
@RequiredArgsConstructor
public class CiCdMetricsFetcherAgent implements ToolAgent {

    public static final String PROJECT_KEY = "project";
    public static final String START_DATE_KEY = "startDate";
    public static final String END_DATE_KEY = "endDate";
    public static final String METRICS_TYPE_KEY = "metricsType";

    private final CiCdApiClient ciCdApiClient;

    @Override
    public String getName() {
        return "cicd-metrics-fetcher";
    }

    @Override
    public String getDescription() {
        return "Собирает DORA метрики из CI/CD системы (Deployment Frequency, Lead Time, MTTR, Change Failure Rate).";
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
        String metricsType = (String) payload.getOrDefault(METRICS_TYPE_KEY, "all");

        Instant startDate = startDateStr != null ? Instant.parse(startDateStr) : Instant.now().minus(Duration.ofDays(30));
        Instant endDate = endDateStr != null ? Instant.parse(endDateStr) : Instant.now();

        log.info("CiCdMetricsFetcherAgent: сбор метрик для проекта {} за период {} - {}", project, startDate, endDate);

        return ciCdApiClient.fetchDoraMetrics(project, startDate, endDate)
                .map(metrics -> {
                    String summary = String.format("DORA метрики собраны для проекта %s. Deployment Frequency: %.2f/день, " +
                                    "Lead Time: %.2f часа, MTTR: %.2f часа, Change Failure Rate: %.2f%%",
                            project,
                            metrics.getDeploymentFrequency(),
                            metrics.getLeadTimeForChanges() / 3600.0,
                            metrics.getMeanTimeToRecovery() / 3600.0,
                            metrics.getChangeFailureRate() * 100);

                    log.info(summary);

                    return new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            summary,
                            Map.of(
                                    "project", project,
                                    "deploymentFrequency", metrics.getDeploymentFrequency(),
                                    "leadTimeForChanges", metrics.getLeadTimeForChanges(),
                                    "meanTimeToRecovery", metrics.getMeanTimeToRecovery(),
                                    "changeFailureRate", metrics.getChangeFailureRate(),
                                    "totalDeployments", metrics.getTotalDeployments(),
                                    "failedDeployments", metrics.getFailedDeployments(),
                                    "periodStart", startDate.toString(),
                                    "periodEnd", endDate.toString()
                            )
                    );
                })
                .onErrorResume(error -> {
                    log.error("Ошибка при сборе CI/CD метрик: {}", error.getMessage());
                    return Mono.just(new AgentResult(
                            getName(),
                            AgentResult.Status.FAILURE,
                            "Ошибка при сборе CI/CD метрик: " + error.getMessage(),
                            Map.of("error", error.getMessage())
                    ));
                });
    }
}