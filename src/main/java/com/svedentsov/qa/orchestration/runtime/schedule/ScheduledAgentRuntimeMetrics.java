package com.svedentsov.qa.orchestration.runtime.schedule;

import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.model.JobExecutionResult;
import com.svedentsov.qa.schedule.model.ScheduledExecutionMode;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;

/**
 * Описывает вложенный компонент Scheduled Agent Runtime Metrics, используемый в контуре планировщика agent runtime.
 */
@Component
public class ScheduledAgentRuntimeMetrics {

    private static final ScheduledAgentRuntimeMetrics NOOP = new ScheduledAgentRuntimeMetrics(null);
    private static final String UNKNOWN = "unknown";
    private static final Set<String> MODES = java.util.Arrays.stream(ScheduledExecutionMode.values())
            .map(Enum::name).collect(java.util.stream.Collectors.toUnmodifiableSet());
    private static final Set<String> FAILURE_TYPES = Set.of(
            ScheduledAgentRuntimeFailureTypes.SCHEDULED_EXECUTION_MODE_INVALID,
            ScheduledAgentRuntimeFailureTypes.SCHEDULED_EXECUTION_MODE_CONFLICT,
            ScheduledAgentRuntimeFailureTypes.SCHEDULED_HANDLER_MISSING,
            ScheduledAgentRuntimeFailureTypes.SCHEDULED_HANDLER_NOT_REGISTERED,
            ScheduledAgentRuntimeFailureTypes.SCHEDULED_HANDLER_FORBIDDEN,
            ScheduledAgentRuntimeFailureTypes.SCHEDULED_HANDLER_PARAMETERS_INVALID,
            ScheduledAgentRuntimeFailureTypes.NO_AGENT_HANDLER_FAILED,
            ScheduledAgentRuntimeFailureTypes.NO_AGENT_HANDLER_EXCEPTION,
            ScheduledAgentRuntimeFailureTypes.GATED_AGENT_GATE_MISSING,
            ScheduledAgentRuntimeFailureTypes.GATED_AGENT_GATE_FAILED,
            ScheduledAgentRuntimeFailureTypes.GATED_AGENT_GATE_EXCEPTION,
            ScheduledAgentRuntimeFailureTypes.GATED_AGENT_INVALID_GATE_RESULT,
            ScheduledAgentRuntimeFailureTypes.GATED_AGENT_FORBIDDEN_OVERRIDE,
            ScheduledAgentRuntimeFailureTypes.GATED_AGENT_UNSAFE_CONTEXT
    );
    private final MeterRegistry meterRegistry;

    public static ScheduledAgentRuntimeMetrics noop() {
        return NOOP;
    }

    ScheduledAgentRuntimeMetrics() {
        this(null);
    }

    @Autowired
    public ScheduledAgentRuntimeMetrics(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    public void record(ScheduledJob job, ScheduledExecutionMode mode, JobExecutionResult result) {
        if (meterRegistry == null || result == null) {
            return;
        }
        Map<?, ?> data = result.data() instanceof Map<?, ?> map ? map : Map.of();
        String modeTag = boundedMode(firstNonBlank(mode == null ? null : mode.name(), stringValue(data.get("executionMode")), UNKNOWN));
        String statusTag = result.success() ? "success" : "failure";
        String agentSkippedTag = booleanTag(data.get("agentSkipped"));
        String wakeAgentTag = booleanTag(firstPresent(data, "wakeAgent", "scheduledGateWakeAgent"));
        String failureTypeTag = boundedFailure(firstNonBlank(result.failureType(), stringValue(data.get("failureType")), "none"));
        counter(
                "scheduled_agent_runtime_executions_total",
                "mode", modeTag,
                "status", statusTag,
                "agentSkipped", agentSkippedTag,
                "wakeAgent", wakeAgentTag,
                "failureType", failureTypeTag
        ).increment();
        String[] documentedTags = documentedTags(job, modeTag, result.success(), failureTypeTag, data);
        counter("scheduled_agent.execution.total", documentedTags).increment();
        if ("NO_AGENT".equals(modeTag)) {
            counter("scheduled_agent.execution.no_agent.total", documentedTags).increment();
            if (!result.success()) {
                counter("scheduled_agent.execution.deterministic_failure", documentedTags).increment();
            }
        }
        if ("GATED_AGENT".equals(modeTag)) {
            counter("scheduled_agent.execution.gated.total", documentedTags).increment();
            if ("false".equals(wakeAgentTag)) {
                counter("scheduled_agent.execution.gated.skipped", documentedTags).increment();
            }
            if ("true".equals(wakeAgentTag)) {
                counter("scheduled_agent.execution.gated.woken", documentedTags).increment();
            }
        }
        if ("true".equals(agentSkippedTag)) {
            counter("scheduled_agent.execution.llm_skipped", documentedTags).increment();
        }
        if (ScheduledAgentRuntimeFailureTypes.GATED_AGENT_INVALID_GATE_RESULT.equals(failureTypeTag)) {
            counter("scheduled_agent.execution.gate_invalid", documentedTags).increment();
        }
    }

    private Counter counter(String name, String... tags) {
        return Counter.builder(name).tags(tags).register(meterRegistry);
    }

    private String[] documentedTags(
            ScheduledJob job,
            String modeTag,
            boolean success,
            String failureTypeTag,
            Map<?, ?> data
    ) {
        return new String[] {
                "execution_mode", modeTag,
                "target_type", targetType(job),
                "handler", handler(job, data),
                "gate_handler", gateHandler(job, data),
                "success", Boolean.toString(success),
                "failure_type", failureTypeTag
        };
    }

    private String targetType(ScheduledJob job) {
        return job == null || job.getTargetType() == null ? UNKNOWN : job.getTargetType().name();
    }

    private String handler(ScheduledJob job, Map<?, ?> data) {
        String value = firstNonBlank(
                job == null ? null : job.getDeterministicHandlerClass(),
                stringValue(data.get("handlerClass")),
                job == null ? null : job.getHandlerClass(),
                UNKNOWN
        );
        return UNKNOWN.equals(value) ? UNKNOWN : "configured";
    }

    private String gateHandler(ScheduledJob job, Map<?, ?> data) {
        String value = firstNonBlank(
                job == null ? null : job.getGateHandlerClass(),
                stringValue(data.get("gateHandlerClass")),
                "none"
        );
        return "none".equals(value) ? "none" : "configured";
    }

    private String boundedMode(String value) {
        String normalized = value == null ? UNKNOWN : value.trim().toUpperCase(java.util.Locale.ROOT);
        return MODES.contains(normalized) ? normalized : UNKNOWN;
    }

    private String boundedFailure(String value) {
        if (value == null || value.isBlank() || "none".equalsIgnoreCase(value)) return "none";
        String normalized = value.trim().toUpperCase(java.util.Locale.ROOT);
        return FAILURE_TYPES.contains(normalized) ? normalized : "other";
    }

    private Object firstPresent(Map<?, ?> data, String... keys) {
        for (String key : keys) {
            if (data.containsKey(key)) {
                return data.get(key);
            }
        }
        return null;
    }

    private String booleanTag(Object value) {
        if (value instanceof Boolean bool) {
            return Boolean.toString(bool);
        }
        if (value instanceof String text && ("true".equalsIgnoreCase(text) || "false".equalsIgnoreCase(text))) {
            return text.toLowerCase();
        }
        return UNKNOWN;
    }

    private String stringValue(Object value) {
        if (value instanceof String text && !text.isBlank()) {
            return text.trim();
        }
        return null;
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return UNKNOWN;
    }
}
