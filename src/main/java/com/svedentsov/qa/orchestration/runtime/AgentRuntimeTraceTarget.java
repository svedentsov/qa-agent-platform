package com.svedentsov.qa.orchestration.runtime;

/**
 * Описывает вложенный компонент Agent Runtime Trace Target, используемый в контуре agent runtime.
 */
public final class AgentRuntimeTraceTarget {

    private AgentRuntimeTraceTarget() {
    }

    public static String safe(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        return AgentRuntimeRedactor.redactText(value);
    }
}
