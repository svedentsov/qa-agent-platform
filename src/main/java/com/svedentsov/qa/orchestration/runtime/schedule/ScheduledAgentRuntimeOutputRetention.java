package com.svedentsov.qa.orchestration.runtime.schedule;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Типизированная политика хранения результата планового runtime-запуска.
 */
record ScheduledAgentRuntimeOutputRetention(
        boolean retainRawOutput,
        int pruneAfterDays,
        String trajectoryStorage
) {

    ScheduledAgentRuntimeOutputRetention {
        trajectoryStorage = safeText(trajectoryStorage);
    }

    static ScheduledAgentRuntimeOutputRetention redacted(int pruneAfterDays) {
        return new ScheduledAgentRuntimeOutputRetention(false, pruneAfterDays, "redacted");
    }

    Map<String, Object> toMap() {
        Map<String, Object> retention = new LinkedHashMap<>();
        retention.put("retainRawOutput", retainRawOutput);
        retention.put("pruneAfterDays", pruneAfterDays);
        retention.put("trajectoryStorage", trajectoryStorage);
        return AgentRuntimeRedactor.redactNullableMap(retention);
    }

    private static String safeText(String value) {
        return value == null ? null : AgentRuntimeRedactor.redactText(value);
    }
}
