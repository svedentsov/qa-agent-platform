package com.svedentsov.qa.audit.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class AuditOperationsAssetsTest {

    @Test
    void dashboardAndAlertsAreRunnableAggregateOnlyContracts() throws Exception {
        ClassLoader loader = getClass().getClassLoader();
        try (InputStream dashboard = loader.getResourceAsStream(
                "observability/audit-operations-dashboard.json"
        ); InputStream alerts = loader.getResourceAsStream(
                "observability/audit-operations-alerts.yml"
        )) {
            assertThat(dashboard).isNotNull();
            assertThat(alerts).isNotNull();
            String dashboardText = new String(dashboard.readAllBytes(), StandardCharsets.UTF_8);
            String alertsText = new String(alerts.readAllBytes(), StandardCharsets.UTF_8);
            JsonNode dashboardJson = new ObjectMapper().readTree(dashboardText);

            assertThat(dashboardJson.path("uid").asText()).isEqualTo("qa-agent-audit-operations");
            assertThat(dashboardJson.path("schemaVersion").asInt()).isGreaterThanOrEqualTo(39);
            assertThat(dashboardJson.path("panels").size()).isGreaterThanOrEqualTo(26);
            Set<Integer> panelIds = new HashSet<>();
            dashboardJson.path("panels").forEach(panel -> {
                assertThat(panelIds.add(panel.path("id").asInt())).isTrue();
                assertThat(panel.path("type").asText()).isEqualTo("timeseries");
                assertThat(panel.path("datasource").path("type").asText()).isEqualTo("prometheus");
                assertThat(panel.path("targets").isEmpty()).isFalse();
                panel.path("targets").forEach(target ->
                        assertThat(target.path("expr").asText()).isNotBlank());
            });
            assertThat(dashboardText).contains(
                    "audit_outbox_oldest_age_seconds",
                    "audit_outbox_quarantined",
                    "audit_retention_backlog",
                    "audit_reconciliation_integrity_mismatches",
                    "audit_retention_receipts_missing",
                    "audit_source_contract_coverage_ratio",
                    "audit_source_runtime_completeness_known",
                    "audit_source_runtime_instrumented_probe_available",
                    "audit_source_runtime_instrumented_coverage_ratio",
                    "audit_source_runtime_instrumented_window_pending",
                    "audit_source_runtime_instrumented_window_missing",
                    "audit_source_runtime_instrumented_window_duplicates",
                    "audit_source_runtime_instrumented_window_event_type_mismatches",
                    "audit_source_runtime_instrumented_window_integrity_mismatches",
                    "audit_events_rejected_total",
                    "audit_query_duration_seconds_bucket",
                    "audit_query_failures_total",
                    "audit_export_jobs_failed_total",
                    "audit_export_backlog",
                    "audit_export_oldest_age_seconds",
                    "audit_export_overdue",
                    "audit_export_cleanup_failures_total",
                    "audit_export_cleanup_repairs_total",
                    "audit_export_metadata_purged_total",
                    "audit_export_monitor_failures_total",
                    "10-operations-runbook.md"
            );
            assertThat(alertsText).contains(
                    "AuditCriticalAppendFailure",
                    "AuditOutboxLagAboveSlo",
                    "AuditQuarantineNotEmpty",
                    "AuditSourceCoverageBelowGate",
                    "AuditInstrumentedRuntimeCompletenessViolation",
                    "audit_source_runtime_instrumented_probe_available",
                    "audit_source_runtime_instrumented_window_missing",
                    "audit_source_runtime_instrumented_window_duplicates",
                    "audit_source_runtime_instrumented_window_event_type_mismatches",
                    "audit_source_runtime_instrumented_window_integrity_mismatches",
                    "AuditRejectedEvent",
                    "AuditQueryFailure",
                    "AuditRetentionBacklog",
                    "AuditRetentionFailure",
                    "AuditIntegrityMismatch",
                    "AuditRetentionReceiptMissingSelfEvent",
                    "AuditExpectedSecurityClassMissing",
                    "AuditExportFailure",
                    "AuditExportBacklog",
                    "AuditExportOverdue",
                    "AuditExportCleanupFailure",
                    "AuditExportMonitorFailure",
                    "10-operations-runbook.md"
            );
            assertRules(alertsText);

            String assets = (dashboardText + alertsText).toLowerCase();
            assertThat(assets).doesNotContain(
                    "actor_id=", "user_id=", "username=", "email=", "event_id=",
                    "target_id=", "request_id=", "correlation_id=", "trace_id=",
                    "remote_address=", "ip_address="
            );
        }
    }

    private void assertRules(String alertsText) {
        assertThat(alertsText).startsWith("groups:");
        String[] blocks = alertsText.split("(?m)^\\s{6}- alert: ");
        assertThat(blocks.length - 1).isGreaterThanOrEqualTo(17);
        Set<String> names = new HashSet<>();
        for (int index = 1; index < blocks.length; index++) {
            String block = blocks[index];
            String name = block.substring(0, block.indexOf('\n')).trim();
            assertThat(names.add(name)).isTrue();
            assertThat(block).contains(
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
