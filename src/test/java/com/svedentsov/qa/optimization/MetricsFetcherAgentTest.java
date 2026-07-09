package com.svedentsov.qa.optimization;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.shared.SystemMetricsService;
import com.svedentsov.qa.web.api.dto.SystemMetricsResponse;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class MetricsFetcherAgentTest {

    @Test
    void returnsCurrentSystemMetricsWhenServiceNameIsAbsent() {
        MetricsFetcherAgent agent = new MetricsFetcherAgent(new StubSystemMetricsService());

        AgentResult result = agent.execute(new AgentContext(Map.of())).block(Duration.ofSeconds(2));

        assertThat(result).isNotNull();
        assertThat(result.agentName()).isEqualTo("metrics-fetcher");
        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
        assertThat(result.summary()).contains("CPU 12.5%", "memory 1024/4096 MB", "GPU: Test GPU");
        assertThat(result.details())
                .containsEntry("available", true)
                .containsEntry("readOnly", true)
                .containsEntry("mode", "current-system")
                .containsEntry("cpuUsage", 12.5d)
                .containsEntry("memoryAvailable", true)
                .containsEntry("memoryUsedMb", 1024L)
                .containsEntry("memoryTotalMb", 4096L)
                .containsEntry("gpuAvailable", true)
                .containsEntry("gpuName", "Test GPU");
    }

    @Test
    @SuppressWarnings("unchecked")
    void preservesHistoricalServiceMetricsModeWhenServiceNameIsPresent() {
        MetricsFetcherAgent agent = new MetricsFetcherAgent(new StubSystemMetricsService());

        AgentResult result = agent.execute(new AgentContext(Map.of("serviceName", "checkout-api")))
                .block(Duration.ofSeconds(2));

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
        assertThat(result.summary()).contains("checkout-api");
        assertThat(result.details()).containsEntry("serviceName", "checkout-api");
        assertThat((List<Map<String, Double>>) result.details().get("historicalMetrics"))
                .hasSize(24 * 7)
                .allSatisfy(point -> assertThat(point).containsKeys("cpu_millicores", "memory_mib"));
    }

    @Test
    void isRegisteredUnderCatalogNameAndAcceptsAgentModeContext() {
        MetricsFetcherAgent agent = new MetricsFetcherAgent(new StubSystemMetricsService());

        assertThat(agent.getName()).isEqualTo("metrics-fetcher");
        assertThat(agent.canHandle(new AgentContext(Map.of()))).isTrue();
    }

    private static final class StubSystemMetricsService extends SystemMetricsService {
        @Override
        public SystemMetricsResponse getMetrics() {
            return new SystemMetricsResponse(
                    12.5d,
                    new SystemMetricsResponse.MemoryInfo(1024L, 4096L, 25.0d),
                    new SystemMetricsResponse.GpuInfo("Test GPU", 7.0d, 512L, 8192L, 42.0d)
            );
        }
    }
}
