package com.svedentsov.qa.agent.orchestration.execution;

import java.util.LinkedHashMap;
import java.util.Map;

public record WorkflowFailureReport(
        String stepId,
        String agentName,
        String failureType,
        String message,
        Map<String, Object> details,
        boolean retryable,
        boolean replanEligible,
        int attempt,
        String timestamp
) {
    public Map<String, Object> toMap() {
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("stepId", stepId);
        report.put("agentName", agentName);
        report.put("failureType", failureType);
        report.put("message", message);
        report.put("details", details == null ? Map.of() : details);
        report.put("retryable", retryable);
        report.put("replanEligible", replanEligible);
        report.put("attempt", attempt);
        report.put("timestamp", timestamp);
        return report;
    }
}
