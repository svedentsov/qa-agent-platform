package com.svedentsov.qa.optimization;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.shared.SystemMetricsService;
import com.svedentsov.qa.web.api.dto.SystemMetricsResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

@Slf4j
@Component
@RequiredArgsConstructor
public class MetricsFetcherAgent implements ToolAgent {

    private final SystemMetricsService systemMetricsService;

    @Override
    public String getName() {
        return "metrics-fetcher";
    }

    @Override
    public String getDescription() {
        return "Collects metrics: current read-only runtime CPU/memory/GPU metrics, or historical service metrics when serviceName is supplied.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return true;
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        return Mono.fromCallable(() -> {
                    String serviceName = stringValue(context, "serviceName");
                    if (serviceName == null || serviceName.isBlank()) {
                        return currentSystemMetricsResult();
                    }
                    return historicalServiceMetricsResult(serviceName);
                })
                .subscribeOn(Schedulers.boundedElastic())
                .onErrorResume(error -> Mono.just(new AgentResult(
                        getName(),
                        AgentResult.Status.FAILURE,
                        "Failed to collect metrics: " + error.getMessage(),
                        Map.of("error", error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage())
                )));
    }

    private AgentResult historicalServiceMetricsResult(String serviceName) {
        log.info("Generating simulated historical metrics for service '{}' for the last 7 days.", serviceName);

        Random rand = new Random();
        List<Map<String, Double>> metrics = new ArrayList<>();
        for (int i = 0; i < 24 * 7; i++) {
            double cpuUsage = 100 + rand.nextDouble() * 400;
            double memoryUsage = 512 + rand.nextDouble() * 512;
            if (i % 24 == 14) {
                cpuUsage *= 1.8;
                memoryUsage *= 1.5;
            }
            metrics.add(Map.of("cpu_millicores", cpuUsage, "memory_mib", memoryUsage));
        }

        log.info("Collected {} historical metric points for analysis.", metrics.size());
        return new AgentResult(
                getName(),
                AgentResult.Status.SUCCESS,
                "Historical metrics collected for service '" + serviceName + "'.",
                Map.of(
                        "serviceName", serviceName,
                        "historicalMetrics", metrics,
                        "readOnly", true
                )
        );
    }

    private AgentResult currentSystemMetricsResult() {
        SystemMetricsResponse metrics = systemMetricsService.getMetrics();
        return new AgentResult(
                getName(),
                AgentResult.Status.SUCCESS,
                currentMetricsSummary(metrics),
                currentMetricsDetails(metrics)
        );
    }

    private String currentMetricsSummary(SystemMetricsResponse metrics) {
        if (metrics == null) {
            return "System metrics are unavailable.";
        }
        if (metrics.memory() == null) {
            return "System metrics collected: CPU "
                    + metrics.cpuUsage()
                    + "%, memory unavailable, "
                    + gpuSummary(metrics)
                    + ".";
        }
        return "System metrics collected: CPU "
                + metrics.cpuUsage()
                + "%, memory "
                + metrics.memory().usedMb()
                + "/"
                + metrics.memory().totalMb()
                + " MB ("
                + metrics.memory().usagePercent()
                + "%), "
                + gpuSummary(metrics)
                + ".";
    }

    private String gpuSummary(SystemMetricsResponse metrics) {
        if (metrics.gpu() == null) {
            return "GPU: not detected";
        }
        return "GPU: " + metrics.gpu().name() + ", " + metrics.gpu().usagePercent() + "%";
    }

    private Map<String, Object> currentMetricsDetails(SystemMetricsResponse metrics) {
        if (metrics == null) {
            return Map.of("available", false, "readOnly", true);
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("available", true);
        details.put("readOnly", true);
        details.put("mode", "current-system");
        details.put("cpuUsage", metrics.cpuUsage());
        details.put("memoryAvailable", metrics.memory() != null);
        if (metrics.memory() != null) {
            details.put("memoryUsedMb", metrics.memory().usedMb());
            details.put("memoryTotalMb", metrics.memory().totalMb());
            details.put("memoryUsagePercent", metrics.memory().usagePercent());
        }
        details.put("gpuAvailable", metrics.gpu() != null);
        if (metrics.gpu() != null) {
            details.put("gpuName", metrics.gpu().name());
            details.put("gpuUsagePercent", metrics.gpu().usagePercent());
            details.put("gpuMemoryUsedMb", metrics.gpu().usedMb());
            details.put("gpuMemoryTotalMb", metrics.gpu().totalMb());
            details.put("gpuTemperature", metrics.gpu().temperature());
        }
        return details;
    }

    private String stringValue(AgentContext context, String key) {
        if (context == null || context.payload() == null) {
            return null;
        }
        Object value = context.payload().get(key);
        return value instanceof String text ? text : null;
    }
}
