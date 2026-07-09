package com.svedentsov.qa.orchestration.runtime.postrun;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeJsonTracePayload;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeTraceEvent;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectory;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Описывает вложенный компонент Post Run Review Trajectory Request Factory, используемый в контуре post-run анализа agent runtime.
 */
@Component
@RequiredArgsConstructor
public class PostRunReviewTrajectoryRequestFactory {

    private static final String SOURCE_AGENT_RUNTIME = "agent_runtime";
    private static final String SOURCE_TASK_BOARD = "agent_task_board";
    private static final String SOURCE_BACKGROUND_DELEGATION = "background_delegation";
    private static final String SOURCE_SCHEDULED_AGENT = "scheduled_agent";

    private final ObjectMapper objectMapper;

    public PostRunReviewRequest fromTrajectory(AgentRuntimeTrajectory trajectory) {
        if (trajectory == null || trajectory.getId() == null) {
            throw new IllegalArgumentException("Saved trajectory is required for post-run review request");
        }
        List<Map<String, Object>> trace = parseTrace(trajectory.getTraceJson());
        return new PostRunReviewRequest(
                trajectory.getId(),
                trajectory.getTaskId(),
                firstText(trace, "tenantId"),
                firstText(trace, "projectId"),
                firstText(trace, "workspaceId"),
                sessionId(trajectory, trace),
                firstText(trace, "runtimeModeId", "modeId", "runtimeMode"),
                firstText(trace, "runtimeModeFingerprint", "modeFingerprint"),
                source(trace),
                false
        );
    }

    boolean isNoAgentScheduledTrace(AgentRuntimeTrajectory trajectory) {
        return parseTrace(trajectory == null ? null : trajectory.getTraceJson()).stream()
                .map(this::eventName)
                .anyMatch(event -> AgentRuntimeTraceEvent.SCHEDULED_NO_AGENT_EXECUTION.equals(event)
                        || AgentRuntimeTraceEvent.SCHEDULED_NO_AGENT_EXECUTION_FAILED.equals(event));
    }

    private List<Map<String, Object>> parseTrace(Json traceJson) {
        if (traceJson == null || traceJson.asString() == null || traceJson.asString().isBlank()) {
            return List.of();
        }
        return AgentRuntimeJsonTracePayload.parseOrEmpty(traceJson.asString(), objectMapper);
    }

    private String sessionId(AgentRuntimeTrajectory trajectory, List<Map<String, Object>> trace) {
        if (trajectory.getSessionId() != null) {
            return trajectory.getSessionId().toString();
        }
        return firstText(trace, "sessionId");
    }

    private String source(List<Map<String, Object>> trace) {
        if (hasEvent(trace, AgentRuntimeTraceEvent.AGENT_TASK_BOARD_RESULT_REENTERED)) {
            return SOURCE_TASK_BOARD;
        }
        if (hasEvent(trace, AgentRuntimeTraceEvent.AGENT_BACKGROUND_CHILD_RESULT_REENTERED)) {
            return SOURCE_BACKGROUND_DELEGATION;
        }
        if (hasEvent(trace, AgentRuntimeTraceEvent.SCHEDULED_AGENT_RUNTIME_RESULT)
                || hasEvent(trace, AgentRuntimeTraceEvent.SCHEDULED_AGENT_RUNTIME_INCOMPLETE)) {
            return SOURCE_SCHEDULED_AGENT;
        }
        String requestSource = firstText(trace, "requestSource");
        return hasText(requestSource) ? normalizeSource(requestSource) : SOURCE_AGENT_RUNTIME;
    }

    private boolean hasEvent(List<Map<String, Object>> trace, String event) {
        if (trace == null || trace.isEmpty() || !hasText(event)) {
            return false;
        }
        return trace.stream()
                .map(this::eventName)
                .anyMatch(event::equals);
    }

    private String eventName(Map<String, Object> event) {
        if (event == null || event.isEmpty()) {
            return "";
        }
        Object value = firstNonNull(event.get("event"), event.get("type"), event.get("name"));
        return value == null ? "" : String.valueOf(value).trim();
    }

    private String firstText(List<Map<String, Object>> trace, String... keys) {
        if (trace == null || trace.isEmpty() || keys == null || keys.length == 0) {
            return null;
        }
        for (String key : keys) {
            String value = firstTextValue(trace, key);
            if (hasText(value)) {
                return value;
            }
        }
        return null;
    }

    private String firstTextValue(Object node, String key) {
        if (node == null || !hasText(key)) {
            return null;
        }
        if (node instanceof Map<?, ?> map) {
            Object direct = map.get(key);
            if (direct != null && !(direct instanceof Map<?, ?>) && !(direct instanceof Iterable<?>)) {
                String value = String.valueOf(direct).trim();
                if (hasText(value)) {
                    return value;
                }
            }
            for (Object value : map.values()) {
                String nested = firstTextValue(value, key);
                if (hasText(nested)) {
                    return nested;
                }
            }
        }
        if (node instanceof Iterable<?> iterable) {
            for (Object item : iterable) {
                String nested = firstTextValue(item, key);
                if (hasText(nested)) {
                    return nested;
                }
            }
        }
        return null;
    }

    private String normalizeSource(String value) {
        String normalized = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        if (!hasText(normalized)) {
            return SOURCE_AGENT_RUNTIME;
        }
        return normalized.length() > 80 ? normalized.substring(0, 80) : normalized;
    }

    private Object firstNonNull(Object... values) {
        if (values == null) {
            return null;
        }
        for (Object value : values) {
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
