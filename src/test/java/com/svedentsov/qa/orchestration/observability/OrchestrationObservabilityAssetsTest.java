package com.svedentsov.qa.orchestration.observability;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class OrchestrationObservabilityAssetsTest {

    @Test
    void dashboardAndAlertContractsArePackagedAndReferenceLifecycleMetrics() throws Exception {
        ClassLoader loader = getClass().getClassLoader();
        try (InputStream dashboard = loader.getResourceAsStream("observability/orchestration-dashboard.json");
             InputStream alerts = loader.getResourceAsStream("observability/orchestration-alerts.yml")) {
            assertThat(dashboard).isNotNull();
            assertThat(alerts).isNotNull();
            String dashboardText = new String(dashboard.readAllBytes(), StandardCharsets.UTF_8);
            String alertsText = new String(alerts.readAllBytes(), StandardCharsets.UTF_8);
            assertAlertRulesAreRunnable(alertsText);
            JsonNode dashboardJson = new ObjectMapper().readTree(dashboardText);
            assertThat(dashboardJson.path("uid").asText()).isEqualTo("qa-agent-orchestration-reliability");
            assertThat(dashboardJson.path("schemaVersion").asInt()).isGreaterThanOrEqualTo(39);
            assertThat(dashboardJson.path("__inputs").path(0).path("name").asText())
                    .isEqualTo("DS_PROMETHEUS");
            assertThat(dashboardJson.path("__inputs").path(0).path("pluginId").asText())
                    .isEqualTo("prometheus");
            assertThat(dashboardJson.path("refresh").asText()).isNotBlank();
            assertThat(dashboardJson.path("panels").size()).isGreaterThanOrEqualTo(15);
            dashboardJson.path("panels").forEach(panel -> {
                assertThat(panel.path("id").asInt()).isPositive();
                assertThat(panel.path("type").asText()).isEqualTo("timeseries");
                assertThat(panel.path("gridPos").isObject()).isTrue();
                assertThat(panel.path("datasource").path("type").asText()).isEqualTo("prometheus");
                assertThat(panel.path("targets").isArray()).isTrue();
                assertThat(panel.path("targets").isEmpty()).isFalse();
                panel.path("targets").forEach(target ->
                        assertThat(target.path("expr").asText()).isNotBlank());
            });
            assertThat(dashboardText).contains(
                    "orchestration_lifecycle_total",
                    "orchestration_lifecycle_duration_seconds_bucket",
                    "orchestration_trace_coverage_total",
                    "scope=\\\"turn\\\"",
                    "scope=\\\"side_effect\\\""
            );
            assertThat(dashboardText).contains(
                    "orchestration_durable_queue_depth",
                    "orchestration_durable_queue_oldest_age_seconds",
                    "orchestration_durable_queue_expired_leases",
                    "orchestration_durable_queue_reconciliation_total",
                    "orchestration_durable_queue_operation_duration_seconds_bucket"
            );
            assertThat(dashboardText).contains(
                    "orchestration_canary_operations_total",
                    "orchestration_canary_operation_duration_seconds_bucket"
            );
            assertThat(alertsText).contains(
                    "OrchestrationLifecycleFailureRateHigh",
                    "OrchestrationTelemetryMissing",
                    "OrchestrationStreamTerminalizationStalled",
                    "OrchestrationTurnTraceCoverageBelowSlo",
                    "OrchestrationSideEffectTraceCoverageBelowSlo",
                    "orchestration_trace_coverage_total",
                    "< 0.99",
                    "< 1",
                    "10-observability-runbook.md",
                    "OrchestrationDurableQueueOldestReadyHigh",
                    "OrchestrationDurableQueueOldestReadyCritical",
                    "OrchestrationDurableQueueExpiredLease",
                    "OrchestrationDurableQueueIsolatedItem",
                    "OrchestrationDurableQueueWorkerUnavailable",
                    "OrchestrationDurableQueueReconciliationMismatch",
                    "25-durable-queue-primitives.md"
            );
            assertThat(alertsText).contains(
                    "OrchestrationCanaryRollbackFailed",
                    "OrchestrationCanaryEmergencyStopTriggered",
                    "OrchestrationCanaryMonitoringFailed",
                    "orchestration_canary_operations_total"
            );
        }
    }

    private static void assertAlertRulesAreRunnable(String alertsText) {
        assertThat(alertsText).startsWith("groups:");
        String[] blocks = alertsText.split("(?m)^\\s{6}- alert: ");
        assertThat(blocks.length - 1).isGreaterThanOrEqualTo(14);
        Set<String> names = new HashSet<>();
        for (int index = 1; index < blocks.length; index++) {
            String block = blocks[index];
            String name = block.substring(0, block.indexOf('\n')).trim();
            assertThat(name).isNotBlank();
            assertThat(names.add(name)).as("duplicate alert %s", name).isTrue();
            assertThat(block).as("complete Prometheus rule %s", name).contains(
                    "\n        expr: ",
                    "\n        for: ",
                    "\n        labels:",
                    "\n          severity: ",
                    "\n        annotations:",
                    "\n          runbook: "
            );
        }
    }
}
