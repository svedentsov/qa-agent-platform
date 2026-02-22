package com.example.ragollama.agent.finops.domain;

import com.example.ragollama.agent.*;
import com.example.ragollama.agent.finops.model.CloudCostReport;
import com.example.ragollama.agent.finops.model.CostBreakdown;
import com.example.ragollama.agent.finops.tools.CloudCostApiClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

/**
 * L2 Tool Agent для сбора данных о затратах на облачную инфраструктуру.
 * Поддерживает AWS, Azure, GCP.
 */
@Slf4j
@Component
@Toolbox(name = "FinOpsTools", description = "Инструменты для анализа облачных затрат и оптимизации ресурсов.")
@AgentMetadata(level = AgentLevel.L2, category = AgentCategory.INFRASTRUCTURE, tags = {"finops", "cloud-costs", "aws", "azure", "gcp"})
@RequiredArgsConstructor
public class CloudCostFetcherAgent implements ToolAgent {

    public static final String PROVIDER_KEY = "provider";
    public static final String START_DATE_KEY = "startDate";
    public static final String END_DATE_KEY = "endDate";
    public static final String GROUP_BY_KEY = "groupBy";
    public static final String PROJECT_KEY = "project";

    private final CloudCostApiClient cloudCostApiClient;

    @Override
    public String getName() {
        return "cloud-cost-fetcher";
    }

    @Override
    public String getDescription() {
        return "Собирает данные о затратах на облачную инфраструктуру (AWS, Azure, GCP).";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey(PROVIDER_KEY) || context.payload().containsKey(PROJECT_KEY);
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Map<String, Object> payload = context.payload();
        String provider = (String) payload.getOrDefault(PROVIDER_KEY, "aws");
        String project = (String) payload.get(PROJECT_KEY);
        String startDateStr = (String) payload.get(START_DATE_KEY);
        String endDateStr = (String) payload.get(END_DATE_KEY);
        String groupBy = (String) payload.getOrDefault(GROUP_BY_KEY, "service");

        Instant startDate = startDateStr != null ? Instant.parse(startDateStr) : Instant.now().minus(Duration.ofDays(30));
        Instant endDate = endDateStr != null ? Instant.parse(endDateStr) : Instant.now();

        log.info("CloudCostFetcherAgent: сбор затрат {} за период {} - {}", provider, startDate, endDate);

        return cloudCostApiClient.fetchCosts(provider, project, startDate, endDate, groupBy)
                .map(report -> {
                    String summary = String.format("Затраты за период: %.2f %s. Топ сервис: %s (%.2f %s)",
                            report.getTotalCost(),
                            report.getCurrency(),
                            report.getTopService() != null ? report.getTopService() : "N/A",
                            report.getTopServiceCost(),
                            report.getCurrency());

                    log.info(summary);

                    return new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            summary,
                            Map.of(
                                    "provider", provider,
                                    "totalCost", report.getTotalCost(),
                                    "currency", report.getCurrency(),
                                    "periodStart", startDate.toString(),
                                    "periodEnd", endDate.toString(),
                                    "breakdown", report.getBreakdown(),
                                    "topService", report.getTopService() != null ? report.getTopService() : "",
                                    "topServiceCost", report.getTopServiceCost(),
                                    "trend", report.getTrend() != null ? report.getTrend() : "unknown"
                            )
                    );
                })
                .onErrorResume(error -> {
                    log.error("Ошибка при сборе облачных затрат: {}", error.getMessage());
                    return Mono.just(new AgentResult(
                            getName(),
                            AgentResult.Status.FAILURE,
                            "Ошибка при сборе облачных затрат: " + error.getMessage(),
                            Map.of("error", error.getMessage())
                    ));
                });
    }
}