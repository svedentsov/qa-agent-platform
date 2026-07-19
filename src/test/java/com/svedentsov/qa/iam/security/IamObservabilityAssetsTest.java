package com.svedentsov.qa.iam.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class IamObservabilityAssetsTest {

    @Test
    void dashboardAndAlertsArePackagedRunnableAndUseOnlyBoundedMetrics() throws Exception {
        ClassLoader loader = getClass().getClassLoader();
        try (InputStream dashboard = loader.getResourceAsStream("observability/iam-security-dashboard.json");
             InputStream alerts = loader.getResourceAsStream("observability/iam-security-alerts.yml")) {
            assertThat(dashboard).isNotNull();
            assertThat(alerts).isNotNull();

            String dashboardText = new String(dashboard.readAllBytes(), StandardCharsets.UTF_8);
            String alertsText = new String(alerts.readAllBytes(), StandardCharsets.UTF_8);
            JsonNode dashboardJson = new ObjectMapper().readTree(dashboardText);

            assertThat(dashboardJson.path("uid").asText()).isEqualTo("qa-agent-iam-security");
            assertThat(dashboardJson.path("schemaVersion").asInt()).isGreaterThanOrEqualTo(39);
            assertThat(dashboardJson.path("__inputs").path(0).path("pluginId").asText())
                    .isEqualTo("prometheus");
            assertThat(dashboardJson.path("refresh").asText()).isNotBlank();
            assertThat(dashboardJson.path("panels").size()).isGreaterThanOrEqualTo(11);

            Set<Integer> panelIds = new HashSet<>();
            dashboardJson.path("panels").forEach(panel -> {
                assertThat(panelIds.add(panel.path("id").asInt())).isTrue();
                assertThat(panel.path("type").asText()).isEqualTo("timeseries");
                assertThat(panel.path("gridPos").isObject()).isTrue();
                assertThat(panel.path("datasource").path("type").asText()).isEqualTo("prometheus");
                assertThat(panel.path("targets").isArray()).isTrue();
                assertThat(panel.path("targets").isEmpty()).isFalse();
                panel.path("targets").forEach(target ->
                        assertThat(target.path("expr").asText()).isNotBlank());
            });

            assertThat(dashboardText).contains(
                    "iam_authentication_events_total",
                    "iam_authorization_decisions_total",
                    "iam_background_authorization_revalidations_total",
                    "iam_admin_mutations_total",
                    "principal_class=\\\"admin\\\"",
                    "iam_audit_retention_backlog",
                    "iam_audit_retention_monitoring_errors_total",
                    "09-operations-runbook.md"
            );
            assertThat(alertsText).contains(
                    "IamLoginFailureRatioHigh",
                    "IamLoginThrottlingSpike",
                    "IamAuthorizationDenyRatioHigh",
                    "IamBackgroundAuthorizationDenied",
                    "IamAdministrativeMutationFailure",
                    "IamAdministratorLoginMissing",
                    "IamAuditRetentionBacklog",
                    "IamAuditRetentionMonitoringError",
                    "09-operations-runbook.md"
            );
            assertAlertRulesAreRunnable(alertsText);

            String allAssets = (dashboardText + alertsText).toLowerCase();
            assertThat(allAssets).doesNotContain(
                    "user_id=",
                    "username=",
                    "email=",
                    "remote_address=",
                    "reason=",
                    "ip_address="
            );
        }
    }

    private static void assertAlertRulesAreRunnable(String alertsText) {
        assertThat(alertsText).startsWith("groups:");
        String[] blocks = alertsText.split("(?m)^\\s{6}- alert: ");
        assertThat(blocks.length - 1).isGreaterThanOrEqualTo(8);
        Set<String> names = new HashSet<>();
        for (int index = 1; index < blocks.length; index++) {
            String block = blocks[index];
            String name = block.substring(0, block.indexOf('\n')).trim();
            assertThat(names.add(name)).as("duplicate alert %s", name).isTrue();
            assertThat(block).as("complete Prometheus rule %s", name).contains(
                    "\n        expr: ",
                    "\n        for: ",
                    "\n        labels:",
                    "\n          severity: ",
                    "\n        annotations:",
                    "\n          summary: ",
                    "\n          runbook: "
            );
        }
    }
}
