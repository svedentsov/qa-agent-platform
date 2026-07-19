package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.shared.privacy.SensitiveValueRedactor;

import java.util.Map;

/**
 * Runtime facade over the shared secret-redaction policy.
 */
public final class AgentRuntimeRedactor {

    public static final String REDACTED = SensitiveValueRedactor.REDACTED;

    private AgentRuntimeRedactor() {
    }

    public static String redactText(String value) {
        return SensitiveValueRedactor.redactText(value);
    }

    public static Map<String, Object> redactMap(Map<String, ?> source) {
        return SensitiveValueRedactor.redactMap(source);
    }

    public static Map<String, Object> redactNullableMap(Map<String, Object> source) {
        return SensitiveValueRedactor.redactNullableMap(source);
    }

    public static Object redactValue(Object value) {
        return SensitiveValueRedactor.redactValue(value);
    }

    public static Object redactValue(String key, Object value) {
        return SensitiveValueRedactor.redactValue(key, value);
    }
}
