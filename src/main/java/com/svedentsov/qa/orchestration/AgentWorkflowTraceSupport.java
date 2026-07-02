package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.agent.AgentOrchestratorService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeFailedException;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRecoverableException;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeTraceEvent;
import com.svedentsov.qa.shared.task.TaskLifecycleService;
import reactor.core.publisher.Flux;
import reactor.util.context.ContextView;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Собирает и нормализует трассу агентского сценария.
 *
 * <p>Обработчик управляет потоковой выдачей и сохранением, а этот класс держит правила трассы маршрута,
 * трассы агентской среды, трассы отмены и преобразования {@code Map}-трассы в UI-события. Так одна схема
 * трассировки используется и в обычном сценарии, и в Hermes-like цикле агентской среды.</p>
 */
final class AgentWorkflowTraceSupport {

    static final String ROUTE_TRACE_CONTEXT_KEY = "com.svedentsov.qa.orchestration.AgentWorkflowIntentHandler.routeTrace";

    private static final String WORKFLOW_COMPLETED = AgentRuntimeTraceEvent.WORKFLOW_COMPLETED;
    private static final String WORKFLOW_FAILED = AgentRuntimeTraceEvent.WORKFLOW_FAILED;
    private static final String WORKFLOW_CANCELLED = AgentRuntimeTraceEvent.WORKFLOW_CANCELLED;
    private static final String WORKFLOW_CANCELLED_MESSAGE = "Агентский сценарий остановлен пользователем.";

    private final AgentWorkflowProperties workflowProperties;
    private final TaskLifecycleService taskLifecycleService;

    AgentWorkflowTraceSupport(AgentWorkflowProperties workflowProperties, TaskLifecycleService taskLifecycleService) {
        this.workflowProperties = workflowProperties == null ? new AgentWorkflowProperties() : workflowProperties;
        this.taskLifecycleService = taskLifecycleService;
    }

    List<Map<String, Object>> runtimeTracePayload(AgentRuntimeResult result) {
        if (result == null || result.trace().isEmpty()) {
            return null;
        }
        if (!workflowProperties.isEmitTrace() || !workflowProperties.isTrajectoryEnabled()) {
            return null;
        }
        return nullableTraceSnapshot(result.trace());
    }

    List<Map<String, Object>> routeTrace(ContextView contextView) {
        if (!workflowProperties.isEmitTrace()
                || contextView == null
                || !contextView.hasKey(ROUTE_TRACE_CONTEXT_KEY)) {
            return null;
        }
        Object value = contextView.get(ROUTE_TRACE_CONTEXT_KEY);
        if (!(value instanceof List<?> events)) {
            return null;
        }
        List<Map<String, Object>> trace = new ArrayList<>();
        for (Object event : events) {
            if (event instanceof Map<?, ?> map) {
                Map<String, Object> normalized = routeEventSnapshot(map);
                if (!normalized.isEmpty()) {
                    trace.add(normalized);
                }
            }
        }
        return trace.isEmpty() ? null : List.copyOf(trace);
    }

    List<Map<String, Object>> mergeTrace(
            List<Map<String, Object>> prefixTrace,
            List<Map<String, Object>> workflowTrace
    ) {
        if (!workflowProperties.isEmitTrace()) {
            return null;
        }
        List<Map<String, Object>> merged = new ArrayList<>();
        if (prefixTrace != null) {
            merged.addAll(traceSnapshot(prefixTrace));
        }
        if (workflowTrace != null) {
            merged.addAll(traceSnapshot(workflowTrace));
        }
        return merged.isEmpty() ? null : List.copyOf(merged);
    }

    Flux<UniversalResponse> workflowTraceEvents(List<Map<String, Object>> trace) {
        if (trace == null || trace.isEmpty()) {
            return Flux.empty();
        }
        return Flux.fromIterable(trace)
                .map(event -> new UniversalResponse.WorkflowTrace(
                        stringValue(event.get("event")),
                        stringValue(event.get("message")),
                        detailsValue(event.get("details"))
                ));
    }

    List<Map<String, Object>> runtimeExceptionTrace(Throwable error) {
        if (error instanceof AgentRuntimeRecoverableException recoverableException) {
            return nullableTraceSnapshot(recoverableException.trace());
        }
        if (error instanceof AgentRuntimeFailedException failedException) {
            return nullableTraceSnapshot(failedException.trace());
        }
        return null;
    }

    List<Map<String, Object>> workflowErrorTrace(Throwable error) {
        if (!workflowProperties.isEmitTrace()) {
            return null;
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("errorType", error.getClass().getSimpleName());
        details.put("message", errorMessage(error));

        Map<String, Object> event = new LinkedHashMap<>();
        event.put("event", WORKFLOW_FAILED);
        event.put("message", "Агентский сценарий завершился ошибкой");
        event.put("details", details);
        return List.of(traceEventSnapshot(event));
    }

    List<Map<String, Object>> workflowCancellationTrace(List<Map<String, Object>> taskTrace) {
        if (!workflowProperties.isEmitTrace()) {
            return null;
        }
        if (hasTerminalRuntimeControlTrace(taskTrace)) {
            return null;
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("status", "CANCELLED");

        Map<String, Object> event = new LinkedHashMap<>();
        event.put("event", WORKFLOW_CANCELLED);
        event.put("message", WORKFLOW_CANCELLED_MESSAGE);
        event.put("details", details);
        return List.of(traceEventSnapshot(event));
    }

    List<Map<String, Object>> taskLifecycleWorkflowTrace(UUID taskId) {
        if (taskId == null || !workflowProperties.isEmitTrace() || taskLifecycleService == null) {
            return null;
        }
        List<UniversalResponse.WorkflowTrace> taskEvents = taskLifecycleService.workflowTraceEvents(taskId);
        if (taskEvents == null || taskEvents.isEmpty()) {
            return null;
        }
        List<Map<String, Object>> trace = new ArrayList<>();
        for (UniversalResponse.WorkflowTrace event : taskEvents) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("event", event.event());
            payload.put("message", event.message());
            payload.put("details", event.details());
            trace.add(traceEventSnapshot(payload));
        }
        return trace.isEmpty() ? null : List.copyOf(trace);
    }

    String cancellationMessage(List<Map<String, Object>> taskTrace) {
        if (taskTrace != null) {
            for (int i = taskTrace.size() - 1; i >= 0; i--) {
                Map<String, Object> event = taskTrace.get(i);
                if (!hasTerminalRuntimeControlTrace(List.of(event))) {
                    continue;
                }
                String message = stringValue(event.get("message"));
                if (message != null && !message.isBlank()) {
                    return message;
                }
            }
        }
        return WORKFLOW_CANCELLED_MESSAGE;
    }

    List<Map<String, Object>> workflowTracePayload(List<AgentResult> results) {
        if (!workflowProperties.isEmitTrace()) {
            return null;
        }
        Optional<AgentResult> traceResult = workflowTraceResult(results);
        if (traceResult.isEmpty()) {
            return null;
        }
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("event", WORKFLOW_COMPLETED);
        event.put("message", "Трассировка агентского сценария");
        event.put("details", traceResult.get().details() == null ? Map.of() : traceResult.get().details());
        return List.of(traceEventSnapshot(event));
    }

    private Optional<AgentResult> workflowTraceResult(List<AgentResult> results) {
        if (results == null) {
            return Optional.empty();
        }
        return results.stream()
                .filter(result -> AgentOrchestratorService.WORKFLOW_TRACE_AGENT.equals(result.agentName()))
                .findFirst();
    }

    private boolean hasTerminalRuntimeControlTrace(List<Map<String, Object>> taskTrace) {
        if (taskTrace == null || taskTrace.isEmpty()) {
            return false;
        }
        return taskTrace.stream()
                .map(event -> stringValue(event.get("event")))
                .anyMatch(AgentRuntimeTraceEvent::isTerminalControlEvent);
    }

    private Map<String, Object> detailsValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            return AgentRuntimeImmutableMaps.copyNestedStringKeys(map);
        }
        return Map.of();
    }

    private List<Map<String, Object>> nullableTraceSnapshot(List<Map<String, Object>> trace) {
        List<Map<String, Object>> snapshot = traceSnapshot(trace);
        return snapshot.isEmpty() ? null : snapshot;
    }

    private List<Map<String, Object>> traceSnapshot(List<Map<String, Object>> trace) {
        if (trace == null || trace.isEmpty()) {
            return List.of();
        }
        return trace.stream()
                .filter(Objects::nonNull)
                .map(AgentWorkflowTraceSupport::traceEventSnapshot)
                .toList();
    }

    private static Map<String, Object> routeEventSnapshot(Map<?, ?> event) {
        Map<String, Object> normalized = new LinkedHashMap<>();
        event.forEach((key, value) -> {
            if (key instanceof String stringKey) {
                normalized.put(stringKey, value);
            }
        });
        return traceEventSnapshot(normalized);
    }

    private static Map<String, Object> traceEventSnapshot(Map<String, Object> event) {
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(event);
    }

    private String stringValue(Object value) {
        return value == null ? null : Objects.toString(value);
    }

    private String errorMessage(Throwable error) {
        if (error == null) {
            return "Неизвестная ошибка";
        }
        String message = error.getMessage();
        return message == null || message.isBlank() ? error.getClass().getSimpleName() : message;
    }
}
