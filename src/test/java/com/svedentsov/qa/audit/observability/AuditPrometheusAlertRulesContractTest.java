package com.svedentsov.qa.audit.observability;

import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class AuditPrometheusAlertRulesContractTest {

    private static final String RULES_RESOURCE = "observability/audit-operations-alerts.yml";
    private static final String TESTS_RESOURCE = "observability/audit-operations-alerts.test.yml";
    private static final Set<String> REQUIRED_RULES = Set.of(
            "AuditCriticalAppendFailure",
            "AuditOutboxLagAboveSlo",
            "AuditQuarantineNotEmpty",
            "AuditSourceCoverageBelowGate",
            "AuditInstrumentedRuntimeCompletenessViolation",
            "AuditRejectedEvent",
            "AuditQueryFailure",
            "AuditRetentionBacklog",
            "AuditRetentionFailure",
            "AuditIntegrityMismatch",
            "AuditRetentionReceiptMissingSelfEvent",
            "AuditOperationsMonitorFailure",
            "AuditExportFailure",
            "AuditExportBacklog",
            "AuditExportOverdue",
            "AuditExportCleanupFailure",
            "AuditExportMonitorFailure",
            "AuditExpectedSecurityClassMissing"
    );

    @Test
    void allMandatoryRulesHaveFiringAndRecoveryAssertions() {
        Map<String, Object> rulesDocument = yaml(RULES_RESOURCE);
        Map<String, String> expressions = expressions(rulesDocument);
        assertThat(expressions.keySet()).containsExactlyInAnyOrderElementsOf(REQUIRED_RULES);

        Map<String, AssertionCoverage> semanticCoverage = semanticCoverage(yaml(TESTS_RESOURCE));
        assertThat(semanticCoverage.keySet()).containsExactlyInAnyOrderElementsOf(REQUIRED_RULES);
        REQUIRED_RULES.forEach(rule -> {
            AssertionCoverage coverage = semanticCoverage.get(rule);
            assertThat(coverage.firing())
                    .as("%s has a firing assertion", rule)
                    .isTrue();
            assertThat(coverage.recovery())
                    .as("%s has a recovery assertion", rule)
                    .isTrue();
        });
    }

    @Test
    void completenessAndExpectedSecurityAlertsFailClosedOnMissingMetrics() {
        Map<String, String> expressions = expressions(yaml(RULES_RESOURCE));

        assertThat(normalize(expressions.get("AuditSourceCoverageBelowGate"))).contains(
                "absent(audit_source_contract_coverage_ratio)",
                "absent(audit_source_runtime_completeness_known)"
        );
        assertThat(normalize(expressions.get("AuditInstrumentedRuntimeCompletenessViolation"))).contains(
                "absent(audit_source_runtime_instrumented_probe_available)",
                "absent(audit_source_runtime_instrumented_window_missing)",
                "absent(audit_source_runtime_instrumented_window_duplicates)",
                "absent(audit_source_runtime_instrumented_window_event_type_mismatches)",
                "absent(audit_source_runtime_instrumented_window_integrity_mismatches)"
        );
        assertThat(normalize(expressions.get("AuditExpectedSecurityClassMissing"))).contains(
                "absent(sum(increase(audit_events_appended_total{category=\"SECURITY_ACCESS\"}[1h])))"
        );
    }

    @Test
    void ruleAndTestFixturesUseOnlyAggregateFixedCardinalityInputs() {
        String fixtures = (resourceText(RULES_RESOURCE) + resourceText(TESTS_RESOURCE)).toLowerCase();
        assertThat(fixtures).doesNotContain(
                "actor_id", "user_id", "username", "email", "event_id",
                "target_id", "request_id", "correlation_id", "trace_id",
                "remote_address", "ip_address", "session_id", "run_id", "task_id",
                "password", "credential", "authorization:", "bearer ", "token="
        );

        Map<String, Object> testsDocument = yaml(TESTS_RESOURCE);
        assertThat(stringList(testsDocument.get("rule_files")))
                .containsExactly("audit-operations-alerts.yml");
    }

    private static Map<String, String> expressions(Map<String, Object> document) {
        Map<String, String> result = new LinkedHashMap<>();
        for (Map<String, Object> group : mapList(document.get("groups"))) {
            for (Map<String, Object> rule : mapList(group.get("rules"))) {
                String name = string(rule.get("alert"));
                assertThat(result.put(name, string(rule.get("expr"))))
                        .as("duplicate alert rule %s", name)
                        .isNull();
            }
        }
        return result;
    }

    private static Map<String, AssertionCoverage> semanticCoverage(Map<String, Object> document) {
        Map<String, MutableCoverage> mutable = new LinkedHashMap<>();
        for (Map<String, Object> testGroup : mapList(document.get("tests"))) {
            for (Map<String, Object> assertion : mapList(testGroup.get("alert_rule_test"))) {
                String name = string(assertion.get("alertname"));
                List<?> expected = list(assertion.get("exp_alerts"));
                MutableCoverage coverage = mutable.computeIfAbsent(name, ignored -> new MutableCoverage());
                if (expected.isEmpty()) {
                    coverage.recovery = true;
                } else {
                    coverage.firing = true;
                }
            }
        }
        Map<String, AssertionCoverage> result = new LinkedHashMap<>();
        mutable.forEach((name, coverage) -> result.put(
                name, new AssertionCoverage(coverage.firing, coverage.recovery)
        ));
        return result;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> yaml(String resource) {
        try (InputStream input = resourceStream(resource)) {
            Object parsed = new Yaml(new SafeConstructor(new LoaderOptions())).load(input);
            assertThat(parsed).as(resource).isInstanceOf(Map.class);
            return (Map<String, Object>) parsed;
        } catch (Exception error) {
            throw new IllegalStateException("Cannot parse " + resource, error);
        }
    }

    private static String resourceText(String resource) {
        try (InputStream input = resourceStream(resource)) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception error) {
            throw new IllegalStateException("Cannot read " + resource, error);
        }
    }

    private static InputStream resourceStream(String resource) {
        InputStream input = AuditPrometheusAlertRulesContractTest.class
                .getClassLoader()
                .getResourceAsStream(resource);
        assertThat(input).as(resource).isNotNull();
        return input;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> mapList(Object value) {
        assertThat(value).isInstanceOf(List.class);
        for (Object item : (List<?>) value) {
            assertThat(item).isInstanceOf(Map.class);
        }
        return (List<Map<String, Object>>) value;
    }

    private static List<?> list(Object value) {
        assertThat(value).isInstanceOf(List.class);
        return (List<?>) value;
    }

    private static List<String> stringList(Object value) {
        List<?> raw = list(value);
        Set<String> distinct = new LinkedHashSet<>();
        raw.forEach(item -> distinct.add(string(item)));
        assertThat(distinct).hasSameSizeAs(raw);
        return distinct.stream().toList();
    }

    private static String string(Object value) {
        assertThat(value).isInstanceOf(String.class);
        return (String) value;
    }

    private static String normalize(String value) {
        return value.replaceAll("\\s+", " ").trim();
    }

    private record AssertionCoverage(boolean firing, boolean recovery) {
    }

    private static final class MutableCoverage {
        private boolean firing;
        private boolean recovery;
    }
}
