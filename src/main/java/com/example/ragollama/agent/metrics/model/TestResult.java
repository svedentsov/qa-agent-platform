package com.example.ragollama.agent.metrics.model;

public record TestResult(
        String className,
        String testName,
        Status status,
        String failureDetails,
        long durationMs
) {
    public enum Status {
        PASSED, FAILED, SKIPPED
    }

    public String getFullName() {
        return className + "." + testName;
    }
}
