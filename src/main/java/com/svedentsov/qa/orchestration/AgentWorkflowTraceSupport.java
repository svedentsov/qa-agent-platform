package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
import com.svedentsov.qa.orchestration.runtime.*;
import com.svedentsov.qa.orchestration.runtime.source.SourceResolutionException;
import com.svedentsov.qa.shared.task.TaskLifecycleService;
import reactor.core.publisher.Flux;
import reactor.util.context.ContextView;

import java.util.*;

/**
 * Собирает и нормализует трассу агентского сценария.
 *
 * <p>Обработчик управляет потоковой выдачей и сохранением, а этот класс держит правила трассы маршрута,
 * трассы агентской среды, трассы отмены и преобразования {@code Map}-трассы в UI-события. Так одна схема
 * трассировки используется и в обычном сценарии, и в цикле агентской среды.</p>
 */
final class AgentWorkflowTraceSupport {

    static final String ROUTE_TRACE_CONTEXT_KEY = "com.svedentsov.qa.orchestration.AgentWorkflowUseCase.routeTrace";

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
        if (result == null) {
            return null;
        }
        List<Map<String, Object>> detailedTrace = workflowProperties.isEmitTrace()
            && workflowProperties.isTrajectoryEnabled()
            ? traceSnapshot(result.trace())
            : List.of();
        return ensureRuntimeStatusTrace(
            detailedTrace,
            result.status(),
            "Итоговый статус агентского режима: " + result.status().name()
        );
    }

    List<Map<String, Object>> runtimeTracePayload(
        AgentRuntimeResult result,
        AgentRuntimeCorrelationIds correlationIds
    ) {
        return withCorrelationPreservingInternalCallPairs(runtimeTracePayload(result), correlationIds);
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
            return terminalRuntimeStatusTrace(workflowTrace);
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

    List<Map<String, Object>> ensureRuntimeStatusTrace(
        List<Map<String, Object>> trace,
        AgentRuntimeStatus status,
        String message
    ) {
        AgentRuntimeStatus effectiveStatus = status == null ? AgentRuntimeStatus.INCOMPLETE : status;
        List<Map<String, Object>> snapshot = new ArrayList<>(traceSnapshot(trace));
        boolean alreadyPresent = snapshot.stream()
            .map(this::runtimeStatusFromEvent)
            .anyMatch(effectiveStatus::equals);
        if (!alreadyPresent) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("runtimeStatus", effectiveStatus.name());
            details.put("status", effectiveStatus.name());
            details.put("runtimeSuccessful", effectiveStatus.successful());
            details.put("runtimeTerminal", effectiveStatus.terminal());

            Map<String, Object> event = new LinkedHashMap<>();
            event.put("event", "agent_runtime_terminal");
            event.put("message", message == null || message.isBlank()
                ? "Агентский режим завершил текущий цикл."
                : message);
            event.put("details", details);
            snapshot.add(traceEventSnapshot(event));
        }
        return List.copyOf(snapshot);
    }

    List<Map<String, Object>> ensureRuntimeStatusTrace(
        List<Map<String, Object>> trace,
        AgentRuntimeStatus status,
        String message,
        AgentRuntimeCorrelationIds correlationIds
    ) {
        return withCorrelationPreservingInternalCallPairs(
            ensureRuntimeStatusTrace(trace, status, message),
            correlationIds
        );
    }

    List<Map<String, Object>> withCorrelation(
        List<Map<String, Object>> trace,
        AgentRuntimeCorrelationIds correlationIds
    ) {
        if (trace == null) {
            return null;
        }
        List<Map<String, Object>> snapshot = traceSnapshot(trace);
        if (correlationIds == null || snapshot.isEmpty()) {
            return snapshot;
        }
        AgentRuntimeCorrelationIds baseCorrelation = correlationIds.withoutToolCallId();
        List<Map<String, Object>> correlated = new ArrayList<>(snapshot.size());
        for (Map<String, Object> event : snapshot) {
            Map<String, Object> enrichedEvent = new LinkedHashMap<>(event);
            Object rawDetails = event.get("details");
            Map<String, Object> details = rawDetails instanceof Map<?, ?> map
                ? AgentRuntimeImmutableMaps.copyNestedStringKeys(map)
                : Map.of();
            enrichedEvent.put("details", baseCorrelation.enrichTraceDetails(details));
            correlated.add(traceEventSnapshot(enrichedEvent));
        }
        return List.copyOf(correlated);
    }

    List<Map<String, Object>> withCorrelationPreservingInternalCallPairs(
        List<Map<String, Object>> trace,
        AgentRuntimeCorrelationIds correlationIds
    ) {
        if (trace == null || correlationIds == null) {
            return trace == null ? null : traceSnapshot(trace);
        }
        AgentRuntimeCorrelationIds baseCorrelation = correlationIds.withoutToolCallId();
        List<Map<String, Object>> correlated = new ArrayList<>();
        for (Map<String, Object> event : traceSnapshot(trace)) {
            Map<String, Object> enrichedEvent = new LinkedHashMap<>(event);
            Object rawDetails = event.get("details");
            Map<String, Object> details = rawDetails instanceof Map<?, ?> map
                ? AgentRuntimeImmutableMaps.copyNestedStringKeys(map)
                : Map.of();
            String eventName = stringValue(event.get("event"));
            Map<String, Object> correlatedDetails;
            if (isInternalCallPairEvent(eventName)
                && details.get("toolCallId") != null
                && hasAuthoritativeBase(details, baseCorrelation)) {
                Object typedRuntimeToolCall = details.get("toolCallId");
                Map<String, Object> sanitized = new LinkedHashMap<>(
                    baseCorrelation.enrichTraceDetails(details)
                );
                sanitized.put("toolCallId", typedRuntimeToolCall);
                correlatedDetails = AgentRuntimeImmutableMaps.copyNestedNullableValues(sanitized);
            } else {
                correlatedDetails = baseCorrelation.enrichTraceDetails(details);
            }
            enrichedEvent.put("details", correlatedDetails);
            correlated.add(traceEventSnapshot(enrichedEvent));
        }
        return List.copyOf(correlated);
    }

    private boolean isInternalCallPairEvent(String event) {
        return AgentRuntimeTraceEvent.AGENT_RUNTIME_DECISION.equals(event)
            || AgentRuntimeTraceEvent.AGENT_RUNTIME_OBSERVATION.equals(event)
            || AgentRuntimeTraceEvent.APPROVAL_REQUIRED.equals(event);
    }

    private boolean hasAuthoritativeBase(
        Map<String, Object> details,
        AgentRuntimeCorrelationIds correlationIds
    ) {
        Map<String, Object> base = correlationIds.toTraceMap();
        return base.entrySet().stream()
            .allMatch(entry -> Objects.equals(entry.getValue(), details.get(entry.getKey())));
    }

    Flux<UniversalResponse> workflowTraceEvents(List<Map<String, Object>> trace) {
        if (trace == null || trace.isEmpty()) {
            return Flux.empty();
        }
        return Flux.fromIterable(trace)
            .filter(event -> !"agent_runtime_terminal".equals(stringValue(event.get("event"))))
            .map(event -> new UniversalResponse.WorkflowTrace(
                stringValue(event.get("event")),
                stringValue(event.get("title")),
                stringValue(event.get("message")),
                detailsValue(event.get("details"))
            ));
    }

    List<Map<String, Object>> runtimeExceptionTrace(Throwable error) {
        if (error instanceof AgentRuntimeDeadlineExceededException deadlineError) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("runtimeStatus", AgentRuntimeStatus.TIMEOUT.name());
            details.put("failureCode", "AGENT_RUNTIME_DEADLINE_EXCEEDED");
            details.put("absoluteDeadline", true);
            details.put("deadlineAt", deadlineError.deadline().toString());
            details.put("remainingDurationMs", 0L);
            details.put("timeoutStage", deadlineError.stage());

            Map<String, Object> event = new LinkedHashMap<>();
            event.put("event", AgentRuntimeTraceEvent.AGENT_RUNTIME_FINAL_ANSWER);
            event.put("message", "Агентский сценарий завершен по абсолютному лимиту времени.");
            event.put("details", details);
            return List.of(traceEventSnapshot(event));
        }
        if (error instanceof SourceResolutionException sourceException) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("failureCode", sourceException.publicFailure().code().name());
            details.put("retryable", sourceException.retryable());

            Map<String, Object> event = new LinkedHashMap<>();
            event.put("event", "agent_source_resolution_failed");
            event.put("message", sourceException.publicFailure().message());
            event.put("details", details);
            return List.of(traceEventSnapshot(event));
        }
        if (error instanceof AgentRuntimeRecoverableException recoverableException) {
            return nullableTraceSnapshot(recoverableException.trace());
        }
        if (error instanceof AgentRuntimeFailedException failedException) {
            return nullableTraceSnapshot(failedException.trace());
        }
        return null;
    }

    List<Map<String, Object>> workflowErrorTrace(
        AgentRuntimeStatus runtimeStatus,
        String userFacingMessage
    ) {
        if (!workflowProperties.isEmitTrace()) {
            return null;
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("failureCode", "AGENT_WORKFLOW_" + runtimeStatus.name());
        details.put("message", userFacingMessage);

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
            payload.put("title", event.title());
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
        Optional<AgentResult> traceResult = pipelineTraceResult(results);
        if (traceResult.isEmpty()) {
            return null;
        }
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("event", WORKFLOW_COMPLETED);
        event.put("message", "Трассировка агентского сценария");
        event.put("details", traceResult.get().details() == null ? Map.of() : traceResult.get().details());
        return List.of(traceEventSnapshot(event));
    }

    private Optional<AgentResult> pipelineTraceResult(List<AgentResult> results) {
        if (results == null) {
            return Optional.empty();
        }
        return results.stream()
            .filter(result -> AgentPipelineExecutionService.PIPELINE_TRACE_AGENT.equals(result.agentName()))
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

    private List<Map<String, Object>> terminalRuntimeStatusTrace(List<Map<String, Object>> trace) {
        if (trace == null || trace.isEmpty()) {
            return null;
        }
        for (int index = trace.size() - 1; index >= 0; index--) {
            Map<String, Object> event = trace.get(index);
            if (runtimeStatusFromEvent(event) != null) {
                return List.of(traceEventSnapshot(event));
            }
        }
        return null;
    }

    private AgentRuntimeStatus runtimeStatusFromEvent(Map<String, Object> event) {
        if (event == null) {
            return null;
        }
        AgentRuntimeStatus status = runtimeStatusValue(event.get("runtimeStatus"));
        if (status != null) {
            return status;
        }
        Object rawDetails = event.get("details");
        if (!(rawDetails instanceof Map<?, ?> details)) {
            return null;
        }
        status = runtimeStatusValue(details.get("runtimeStatus"));
        if (status != null) {
            return status;
        }
        Object nested = details.get("details");
        if (nested instanceof Map<?, ?> nestedDetails) {
            return runtimeStatusValue(nestedDetails.get("runtimeStatus"));
        }
        return null;
    }

    private AgentRuntimeStatus runtimeStatusValue(Object value) {
        String text = stringValue(value);
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return AgentRuntimeStatus.valueOf(text.trim().toUpperCase());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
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

}
