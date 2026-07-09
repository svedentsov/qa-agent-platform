package com.svedentsov.qa.orchestration.runtime.schedule;

import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.model.ScheduledExecutionMode;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Описывает вложенный компонент Scheduled Execution Mode Resolver, используемый в контуре планировщика agent runtime.
 */
final class ScheduledExecutionModeResolver {

    ScheduledExecutionMode resolve(ScheduledJob job, Map<String, Object> parameters) {
        if (job != null && job.getExecutionMode() != null) {
            return job.getExecutionMode();
        }
        return resolve(parameters);
    }

    ScheduledExecutionMode resolve(Map<String, Object> parameters) {
        Map<String, Object> payload = parameters == null ? Map.of() : parameters;
        Set<ScheduledExecutionMode> requested = new LinkedHashSet<>();
        String explicit = stringValue(payload.get("executionMode"));
        if (explicit != null) {
            requested.add(parseExplicit(explicit));
        }
        if (booleanValue(payload.get("noAgent"))) {
            requested.add(ScheduledExecutionMode.NO_AGENT);
        }
        if (booleanValue(payload.get("gatedAgent"))) {
            requested.add(ScheduledExecutionMode.GATED_AGENT);
        }
        if (requested.size() > 1) {
            throw new ScheduledExecutionModeException(
                    "Scheduled execution mode flags are conflicting.",
                    ScheduledAgentRuntimeFailureTypes.SCHEDULED_EXECUTION_MODE_CONFLICT
            );
        }
        return requested.stream().findFirst().orElse(ScheduledExecutionMode.AGENT);
    }

    private ScheduledExecutionMode parseExplicit(String value) {
        String normalized = value.trim()
                .replace('-', '_')
                .replace(' ', '_')
                .toUpperCase(Locale.ROOT);
        try {
            return ScheduledExecutionMode.valueOf(normalized);
        } catch (IllegalArgumentException ex) {
            throw new ScheduledExecutionModeException(
                    "Unsupported scheduled execution mode: " + value,
                    ScheduledAgentRuntimeFailureTypes.SCHEDULED_EXECUTION_MODE_INVALID
            );
        }
    }

    private boolean booleanValue(Object value) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value instanceof String text) {
            return Boolean.parseBoolean(text.trim());
        }
        return false;
    }

    private String stringValue(Object value) {
        if (value instanceof String text && !text.isBlank()) {
            return text.trim();
        }
        return null;
    }
}
