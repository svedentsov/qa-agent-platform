package com.svedentsov.qa.agent.analytics.domain;

import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Component
@AgentMetadata(level = AgentLevel.L3, category = AgentCategory.ANALYTICS, tags = {"simulation", "analysis", "risk"})
public class SimulationAnalysisAgent implements ToolAgent {

    @Override
    public String getName() {
        return "simulation-analysis";
    }

    @Override
    public String getDescription() {
        return "Analyzes simulation runs, highlights risky scenarios and recommends stabilization actions.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("simulationResults") || context.payload().containsKey("scenarios");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Map<String, Object> payload = context.payload();
        Map<?, ?> source = source(payload);
        List<Map<String, Object>> scenarios = scenarios(source, payload);

        if (scenarios.isEmpty()) {
            return Mono.just(AgentResult.failure(getName(), "simulationResults.scenarios or scenarios is required."));
        }

        List<Map<String, Object>> risks = new ArrayList<>();
        List<Map<String, Object>> normalizedScenarios = new ArrayList<>();
        int passed = 0;

        for (Map<String, Object> scenario : scenarios) {
            Map<String, Object> normalized = normalizeScenario(scenario);
            normalizedScenarios.add(normalized);
            String status = stringValue(normalized.get("status")).toUpperCase(Locale.ROOT);
            if ("PASS".equals(status)) {
                passed++;
            } else {
                risks.add(Map.of(
                        "scenario", normalized.get("name"),
                        "status", status,
                        "reason", normalized.get("riskReason")
                ));
            }
        }

        String overallStatus = risks.isEmpty() ? "PASS" : risks.size() == scenarios.size() ? "FAIL" : "WARN";
        List<String> recommendations = recommendations(risks);
        Map<String, Object> analysis = new LinkedHashMap<>();
        analysis.put("overallStatus", overallStatus);
        analysis.put("scenarioCount", scenarios.size());
        analysis.put("passedCount", passed);
        analysis.put("riskCount", risks.size());
        analysis.put("scenarios", normalizedScenarios);
        analysis.put("risks", risks);
        analysis.put("recommendations", recommendations);

        String summary = "Simulation analysis completed: " + scenarios.size()
                + " scenarios, " + risks.size() + " risks, status " + overallStatus + ".";

        return Mono.just(new AgentResult(
                getName(),
                AgentResult.Status.SUCCESS,
                summary,
                Map.of("simulationAnalysis", analysis)
        ));
    }

    private Map<?, ?> source(Map<String, Object> payload) {
        Object raw = payload.get("simulationResults");
        return raw instanceof Map<?, ?> map ? map : payload;
    }

    private List<Map<String, Object>> scenarios(Map<?, ?> source, Map<String, Object> payload) {
        Object raw = source.get("scenarios");
        if (!(raw instanceof List<?>)) {
            raw = payload.get("scenarios");
        }
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        List<Map<String, Object>> scenarios = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof Map<?, ?> map) {
                Map<String, Object> scenario = new LinkedHashMap<>();
                map.forEach((key, value) -> scenario.put(String.valueOf(key), value));
                scenarios.add(scenario);
            }
        }
        return scenarios;
    }

    private Map<String, Object> normalizeScenario(Map<String, Object> scenario) {
        String name = firstNonBlank(scenario, "name", "scenario", "id", "title");
        if (name.isBlank()) {
            name = "unnamed-scenario";
        }
        double successRate = numberValue(scenario.get("successRate"), -1);
        double errorRate = numberValue(scenario.get("errorRate"), -1);
        double latencyMs = numberValue(scenario.get("latencyMs"), numberValue(scenario.get("p95LatencyMs"), -1));

        String explicitStatus = stringValue(scenario.get("status")).toUpperCase(Locale.ROOT);
        String status = status(explicitStatus, successRate, errorRate);
        String riskReason = riskReason(status, successRate, errorRate, latencyMs);

        Map<String, Object> normalized = new LinkedHashMap<>();
        normalized.put("name", name);
        normalized.put("status", status);
        if (successRate >= 0) {
            normalized.put("successRate", successRate);
        }
        if (errorRate >= 0) {
            normalized.put("errorRate", errorRate);
        }
        if (latencyMs >= 0) {
            normalized.put("latencyMs", latencyMs);
        }
        normalized.put("riskReason", riskReason);
        return normalized;
    }

    private String status(String explicitStatus, double successRate, double errorRate) {
        if ("PASS".equals(explicitStatus) || "SUCCESS".equals(explicitStatus)) {
            return "PASS";
        }
        if ("FAIL".equals(explicitStatus) || "FAILED".equals(explicitStatus) || "ERROR".equals(explicitStatus)) {
            return "FAIL";
        }
        if ("WARN".equals(explicitStatus) || "DEGRADED".equals(explicitStatus)) {
            return "WARN";
        }
        if (successRate >= 0 && successRate < 0.95) {
            return "FAIL";
        }
        if (errorRate > 0.05) {
            return "FAIL";
        }
        if ((successRate >= 0 && successRate < 0.99) || errorRate > 0) {
            return "WARN";
        }
        return "PASS";
    }

    private String riskReason(String status, double successRate, double errorRate, double latencyMs) {
        if ("PASS".equals(status)) {
            return "No material risk detected.";
        }
        List<String> reasons = new ArrayList<>();
        if (successRate >= 0 && successRate < 0.99) {
            reasons.add("successRate=" + successRate);
        }
        if (errorRate > 0) {
            reasons.add("errorRate=" + errorRate);
        }
        if (latencyMs > 1000) {
            reasons.add("latencyMs=" + latencyMs);
        }
        return reasons.isEmpty() ? "Scenario status is " + status + "." : String.join(", ", reasons);
    }

    private List<String> recommendations(List<Map<String, Object>> risks) {
        if (risks.isEmpty()) {
            return List.of("Keep the current simulation suite as a release-readiness guard.");
        }
        return List.of(
                "Block promotion until failing or degraded simulation scenarios are retested.",
                "Add regression tests for each risky scenario before closing the issue.",
                "Compare risky scenario metrics against the previous stable baseline."
        );
    }

    private String firstNonBlank(Map<String, Object> map, String... keys) {
        for (String key : keys) {
            String value = stringValue(map.get(key));
            if (!value.isBlank()) {
                return value;
            }
        }
        return "";
    }

    private double numberValue(Object value, double fallback) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        try {
            return value == null ? fallback : Double.parseDouble(String.valueOf(value));
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private String stringValue(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }
}
