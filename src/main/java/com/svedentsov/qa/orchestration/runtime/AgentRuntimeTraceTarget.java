package com.svedentsov.qa.orchestration.runtime;

final class AgentRuntimeTraceTarget {

    private AgentRuntimeTraceTarget() {
    }

    static String safe(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        return AgentRuntimeRedactor.redactText(value);
    }
}
