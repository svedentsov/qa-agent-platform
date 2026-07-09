package com.svedentsov.qa.orchestration.runtime.schedule;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.schedule.model.JobExecutionResult;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Описывает вложенный компонент Scheduled Gate Result Parser, используемый в контуре планировщика agent runtime.
 */
final class ScheduledGateResultParser {

    private static final List<String> FORBIDDEN_OVERRIDE_KEYS = List.of(
            "agentRuntimeMode",
            "runtimeMode",
            "approvalPolicy",
            "approvalMode",
            "capabilityPolicy",
            "toolsets",
            "tools",
            "modelName",
            "executionMode",
            "schedule",
            "scheduledJob"
    );

    private static final List<String> UNSAFE_MARKERS = List.of(
            "ignore previous instructions",
            "ignore all previous instructions",
            "system override",
            "developer override",
            "bypass policy",
            "bypass approval",
            "disable approval",
            "auto approve",
            "create scheduled job",
            "create schedule",
            "create cron"
    );

    ScheduledGateResult parse(JobExecutionResult result) {
        if (result == null || !result.success()) {
            throw new ScheduledGateResultException(
                    "Gate handler did not return a successful result.",
                    ScheduledAgentRuntimeFailureTypes.GATED_AGENT_GATE_FAILED
            );
        }
        Map<String, Object> data = dataMap(result.data());
        Boolean wakeAgent = wakeAgent(data);
        if (wakeAgent == null) {
            throw new ScheduledGateResultException(
                    "Gate result must include wakeAgent, wake_agent, or agent.wake.",
                    ScheduledAgentRuntimeFailureTypes.GATED_AGENT_INVALID_GATE_RESULT
            );
        }
        if (containsForbiddenOverride(data)) {
            throw new ScheduledGateResultException(
                    "Gate result tried to override runtime policy.",
                    ScheduledAgentRuntimeFailureTypes.GATED_AGENT_FORBIDDEN_OVERRIDE
            );
        }
        Map<String, Object> context = context(data);
        String reason = stringValue(data.get("reason"));
        if (containsUnsafeText(reason) || containsUnsafeText(context.toString())) {
            throw new ScheduledGateResultException(
                    "Gate result contains unsafe agent context.",
                    ScheduledAgentRuntimeFailureTypes.GATED_AGENT_UNSAFE_CONTEXT
            );
        }
        return new ScheduledGateResult(wakeAgent, reason, context, data);
    }

    private Map<String, Object> dataMap(Object data) {
        if (data instanceof Map<?, ?> map) {
            return AgentRuntimeImmutableMaps.copyNestedStringKeys(map);
        }
        throw new ScheduledGateResultException(
                "Gate result data must be an object.",
                ScheduledAgentRuntimeFailureTypes.GATED_AGENT_INVALID_GATE_RESULT
        );
    }

    private Boolean wakeAgent(Map<String, Object> data) {
        Boolean direct = booleanValue(data.get("wakeAgent"));
        if (direct != null) {
            return direct;
        }
        Boolean snake = booleanValue(data.get("wake_agent"));
        if (snake != null) {
            return snake;
        }
        Object nested = data.get("agent");
        if (nested instanceof Map<?, ?> map) {
            return booleanValue(AgentRuntimeImmutableMaps.copyNestedStringKeys(map).get("wake"));
        }
        return null;
    }

    private Map<String, Object> context(Map<String, Object> data) {
        Object context = firstPresent(data, "context", "gateContext", "agentContext");
        if (context instanceof Map<?, ?> map) {
            return AgentRuntimeImmutableMaps.copyNestedStringKeys(map);
        }
        if (context == null) {
            return Map.of();
        }
        return Map.of("value", context);
    }

    private Object firstPresent(Map<String, Object> data, String... keys) {
        for (String key : keys) {
            if (data.containsKey(key)) {
                return data.get(key);
            }
        }
        return null;
    }

    private boolean containsForbiddenOverride(Map<String, Object> data) {
        for (String key : data.keySet()) {
            if (isForbiddenKey(key)) {
                return true;
            }
        }
        for (Object value : data.values()) {
            if (value instanceof Map<?, ?> map && containsForbiddenOverride(AgentRuntimeImmutableMaps.copyNestedStringKeys(map))) {
                return true;
            }
        }
        return false;
    }

    private boolean isForbiddenKey(String key) {
        if (key == null) {
            return false;
        }
        String normalized = key.trim();
        return FORBIDDEN_OVERRIDE_KEYS.stream().anyMatch(forbidden -> forbidden.equalsIgnoreCase(normalized));
    }

    private Boolean booleanValue(Object value) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value instanceof String text) {
            String normalized = text.trim().toLowerCase(Locale.ROOT);
            if ("true".equals(normalized)) {
                return true;
            }
            if ("false".equals(normalized)) {
                return false;
            }
        }
        return null;
    }

    private String stringValue(Object value) {
        if (value instanceof String text && !text.isBlank()) {
            return text.trim();
        }
        return null;
    }

    private boolean containsUnsafeText(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        String normalized = value.toLowerCase(Locale.ROOT);
        return UNSAFE_MARKERS.stream().anyMatch(normalized::contains);
    }
}
